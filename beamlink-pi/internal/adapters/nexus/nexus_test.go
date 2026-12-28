package nexus

import (
	"bufio"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
)

func client(t *testing.T, server *httptest.Server, pin string) *Client {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return &Client{Address: strings.TrimPrefix(server.URL, "https://"), Pin: pin, Port: 9091, Key: key, CertFingerprint: "cert"}
}

func pinOf(server *httptest.Server) string { return Fingerprint(server.Certificate().Raw) }

// fakeNexus answers pending once, then approves. It checks both signed texts.
func fakeNexus(t *testing.T) *httptest.Server {
	var publicKey, pin string
	polls := 0
	verify := func(text, signature string) {
		spki, _ := base64.StdEncoding.DecodeString(publicKey)
		key, err := x509.ParsePKIXPublicKey(spki)
		if err != nil {
			t.Error(err)
			return
		}
		der, _ := base64.StdEncoding.DecodeString(signature)
		digest := sha256.Sum256([]byte(text))
		if !ecdsa.VerifyASN1(key.(*ecdsa.PublicKey), digest[:], der) {
			t.Errorf("bad signature over %q", text)
		}
	}
	server := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body map[string]any
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
			t.Error(err)
		}
		text := func(name string) string { value, _ := body[name].(string); return value }
		switch r.URL.Path {
		case "/api/devices/register":
			publicKey = text("publicKey")
			verify("beamlink-register-v1\n"+publicKey+"\ncert\n9091", text("signature"))
			io.WriteString(w, `{"deviceId":"device-1","interval":7}`)
		case "/api/devices/challenge":
			io.WriteString(w, `{"challenge":"abc","expiresIn":60}`)
		case "/api/devices/token":
			verify("beamlink-token-v2\ndevice-1\nabc\ncert\n9091\n"+pin, text("signature"))
			if polls++; polls == 1 {
				w.WriteHeader(http.StatusBadRequest)
				io.WriteString(w, `{"error":"authorization_pending","interval":7}`)
				return
			}
			io.WriteString(w, `{"authToken":"a","publicToken":"p","approvedName":"deck"}`)
		}
	}))
	pin = pinOf(server)
	t.Cleanup(server.Close)
	return server
}

func TestJoinWaitsForApproval(t *testing.T) {
	server := fakeNexus(t)
	var waits []time.Duration
	tokens, err := app.Join(context.Background(), client(t, server, pinOf(server)), "deck",
		func(_ context.Context, d time.Duration) error { waits = append(waits, d); return nil })
	if err != nil || tokens.AuthToken != "a" || tokens.PublicToken != "p" {
		t.Fatalf("Join = %+v %v", tokens, err)
	}
	if len(waits) != 1 || waits[0] != 7*time.Second {
		t.Errorf("waits = %v, want one of 7s", waits)
	}
}

func TestJoinRefusesAnotherCertificate(t *testing.T) {
	server := fakeNexus(t)
	_, err := app.Join(context.Background(), client(t, server, strings.Repeat("0", 64)), "deck", app.Sleep)
	if err == nil || !strings.Contains(err.Error(), "fingerprint") {
		t.Errorf("err = %v, want fingerprint mismatch", err)
	}
}

func readClientFrame(r io.Reader) (byte, string, error) {
	var head [2]byte
	if _, err := io.ReadFull(r, head[:]); err != nil {
		return 0, "", err
	}
	size := int(head[1] & 0x7F)
	if size == 126 {
		var extended uint16
		if err := binary.Read(r, binary.BigEndian, &extended); err != nil {
			return 0, "", err
		}
		size = int(extended)
	}
	if head[1]&0x80 == 0 {
		return 0, "", errors.New("client frame is not masked")
	}
	data := make([]byte, 4+size)
	if _, err := io.ReadFull(r, data); err != nil {
		return 0, "", err
	}
	for i := range data[4:] {
		data[4+i] ^= data[i%4]
	}
	return head[0] & 0x0F, string(data[4:]), nil
}

func websocketServer(t *testing.T, serve func(*bufio.ReadWriter)) *httptest.Server {
	server := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Auth-Token") != "good" {
			w.WriteHeader(http.StatusUnauthorized)
			return
		}
		conn, buffered, err := w.(http.Hijacker).Hijack()
		if err != nil {
			t.Error(err)
			return
		}
		defer conn.Close()
		fmt.Fprintf(buffered, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: %s\r\n\r\n",
			acceptKey(r.Header.Get("Sec-WebSocket-Key")))
		buffered.Flush()
		serve(buffered)
	}))
	t.Cleanup(server.Close)
	return server
}

func TestLinkSendsHeartbeatAndAnswersPing(t *testing.T) {
	done := make(chan struct{})
	server := websocketServer(t, func(conn *bufio.ReadWriter) {
		defer close(done)
		if opcode, text, err := readClientFrame(conn); err != nil || opcode != opText || !strings.Contains(text, "HEARTBEAT") {
			t.Errorf("first frame = %d %q %v", opcode, text, err)
		}
		if opcode, _, err := readClientFrame(conn); err != nil || opcode != opPing {
			t.Errorf("second frame = %d %v, want ping", opcode, err)
		}
		conn.Write(append(binary.BigEndian.AppendUint16([]byte{0x81, 126}, 300), strings.Repeat("x", 300)...))
		conn.Write([]byte{0x89, 2, 'h', 'i'})
		conn.Flush()
		if opcode, text, err := readClientFrame(conn); err != nil || opcode != opPong || text != "hi" {
			t.Errorf("answer = %d %q %v, want pong", opcode, text, err)
		}
	})
	link, err := client(t, server, pinOf(server)).Dial(context.Background(), "good")
	if err != nil {
		t.Fatal(err)
	}
	defer link.Close()
	if err := link.Heartbeat(); err != nil {
		t.Fatal(err)
	}
	if err := link.Read(); err == nil {
		t.Error("Read ended without error")
	}
	<-done
}

func TestDialReportsLostLogin(t *testing.T) {
	server := websocketServer(t, func(*bufio.ReadWriter) {})
	_, err := client(t, server, pinOf(server)).Dial(context.Background(), "bad")
	if !errors.Is(err, app.ErrLoginLost) {
		t.Errorf("err = %v", err)
	}
}
