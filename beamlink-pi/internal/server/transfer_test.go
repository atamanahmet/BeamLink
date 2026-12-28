package server

import (
	"bytes"
	"context"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/adapters/disk"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

const (
	senderID = "11111111-1111-1111-1111-111111111111"
	publicID = "pub"
)

func id(n int) string { return fmt.Sprintf("00000000-0000-0000-0000-%012d", n) }

type recorder struct {
	failed, resumed []string
}

func (r *recorder) FailNotify(_ context.Context, _ domain.Sender, fileID, _ string) error {
	r.failed = append(r.failed, fileID)
	return nil
}

func (r *recorder) ResumeNotify(_ context.Context, _ domain.Sender, fileID string) error {
	r.resumed = append(r.resumed, fileID)
	return nil
}

func (r *recorder) Sender(_ context.Context, deviceID string) (domain.Sender, bool, error) {
	return domain.Sender{ID: deviceID}, deviceID == senderID, nil
}

// deck is one Pi on a temporary card. boot starts it again over the same files.
type deck struct {
	t          *testing.T
	music      string
	animations string
	key        *rsa.PrivateKey
	calls      *recorder
	clock      time.Time
	receiver   *app.Receiver
	handler    http.Handler
}

func newDeck(t *testing.T) *deck {
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	card := t.TempDir()
	d := &deck{t: t, music: filepath.Join(card, "Music"), animations: filepath.Join(card, "Animations"), key: key, clock: time.Now()}
	d.boot()
	return d
}

func (d *deck) boot() {
	public, err := x509.MarshalPKIXPublicKey(&d.key.PublicKey)
	if err != nil {
		d.t.Fatal(err)
	}
	account := app.NewAccount(domain.State{Tokens: domain.Tokens{NexusPublicKey: base64.StdEncoding.EncodeToString(public)}}, nil)
	d.calls = &recorder{}
	staging := disk.Staging{Music: d.music, Animations: d.animations}
	d.receiver = app.NewReceiver(staging, d.calls, 0, func() time.Time { return d.clock })
	if err := d.receiver.Recover(); err != nil {
		d.t.Fatal(err)
	}
	d.handler = (&Server{Receiver: d.receiver, Account: account, Senders: d.calls}).Handler()
}

func (d *deck) token(subject string) string {
	encode := func(v string) string { return base64.RawURLEncoding.EncodeToString([]byte(v)) }
	text := encode(`{"alg":"RS256"}`) + "." + encode(fmt.Sprintf(
		`{"iss":"beamlink-nexus","sub":%q,"type":"DEVICE_PUBLIC","publicId":%q,"exp":%d}`,
		subject, publicID, time.Now().Add(time.Hour).Unix()))
	digest := sha256.Sum256([]byte(text))
	signature, err := rsa.SignPKCS1v15(rand.Reader, d.key, crypto.SHA256, digest[:])
	if err != nil {
		d.t.Fatal(err)
	}
	return text + "." + base64.RawURLEncoding.EncodeToString(signature)
}

func (d *deck) call(method, path string, body io.Reader, headers map[string]string) (int, map[string]any) {
	r := httptest.NewRequest(method, "/api/transfers/"+path, body)
	r.RemoteAddr = "192.168.1.5:1234"
	r.Header.Set("X-Public-Token", d.token(senderID))
	r.Header.Set("X-Public-Id", publicID)
	for name, value := range headers {
		r.Header.Set(name, value)
	}
	w := httptest.NewRecorder()
	d.handler.ServeHTTP(w, r)
	reply := map[string]any{}
	if w.Body.Len() > 0 {
		if err := json.Unmarshal(w.Body.Bytes(), &reply); err != nil {
			d.t.Fatalf("%s %s: %v in %q", method, path, err, w.Body)
		}
	}
	return w.Code, reply
}

func (d *deck) chunk(n int, data []byte, offset, total int) (int, map[string]any) {
	sum := sha256.Sum256(data)
	return d.call("PATCH", id(n)+"/chunk", bytes.NewReader(data), map[string]string{
		"Content-Range":  fmt.Sprintf("bytes %d-%d/%d", offset, offset+len(data)-1, total),
		"X-Chunk-SHA256": hex.EncodeToString(sum[:]),
	})
}

// album registers a folder with files numbered from 1.
func (d *deck) album(sizes map[string]int, order ...string) int {
	var files []string
	for i, name := range order {
		files = append(files, fmt.Sprintf(`{"transferId":%q,"relativePath":%q,"fileSize":%d}`, id(i+1), name, sizes[name]))
	}
	status, _ := d.call("POST", "receive-directory", strings.NewReader(fmt.Sprintf(
		`{"directoryTransferId":%q,"sourceDeviceId":%q,"directoryName":"Album","files":[%s]}`,
		id(99), senderID, strings.Join(files, ","))), nil)
	return status
}

func (d *deck) files(root string) []string {
	var out []string
	filepath.WalkDir(root, func(path string, entry os.DirEntry, err error) error {
		if err == nil && !entry.IsDir() {
			name, _ := filepath.Rel(root, path)
			out = append(out, filepath.ToSlash(name))
		}
		return nil
	})
	return out
}

func TestAlbumAppearsOnlyWhenComplete(t *testing.T) {
	d := newDeck(t)
	sizes := map[string]int{"01.flac": 6, "cover.jpg": 3, "setup.exe": 3}
	if status := d.album(sizes, "01.flac", "cover.jpg", "setup.exe"); status != 200 {
		t.Fatalf("register = %d", status)
	}
	d.chunk(1, []byte("abc"), 0, 6)
	d.chunk(2, []byte("jpg"), 0, 3)
	if _, reply := d.chunk(1, []byte("def"), 3, 6); reply["complete"] != true {
		t.Fatalf("last chunk of file 1 = %v", reply)
	}
	for _, name := range d.files(d.music) {
		if !strings.HasPrefix(name, ".beamlink-partial/") {
			t.Fatalf("%s visible before the album is complete", name)
		}
	}
	d.chunk(3, []byte("exe"), 0, 3)
	want := []string{"Album/01.flac", "Album/cover.jpg"}
	if got := d.files(d.music); !slices.Equal(got, want) {
		t.Errorf("music = %v, want %v", got, want)
	}
	data, err := os.ReadFile(filepath.Join(d.music, "Album", "01.flac"))
	if err != nil || string(data) != "abcdef" {
		t.Errorf("track = %q %v", data, err)
	}
	if status, reply := d.chunk(1, []byte("def"), 3, 6); status != 200 || reply["complete"] != true {
		t.Errorf("repeated last chunk = %d %v", status, reply)
	}
}

func TestBadChunkDoesNotMoveTheOffset(t *testing.T) {
	d := newDeck(t)
	d.album(map[string]int{"01.flac": 6}, "01.flac")
	status, reply := d.call("PATCH", id(1)+"/chunk", strings.NewReader("abc"), map[string]string{
		"Content-Range": "bytes 0-2/6", "X-Chunk-SHA256": strings.Repeat("0", 64),
	})
	if status != 422 || reply["code"] != "CHUNK_CHECKSUM_MISMATCH" {
		t.Fatalf("bad hash = %d %v", status, reply)
	}
	if status, reply := d.chunk(1, []byte("def"), 3, 6); status != 409 || reply["expectedOffset"] != 0.0 {
		t.Errorf("early chunk = %d %v, want 409 expecting 0", status, reply)
	}
}

func TestRestartAsksTheSenderAndFinishes(t *testing.T) {
	d := newDeck(t)
	big := domain.MaxChunk
	total := 3*big + 1
	sizes := map[string]int{"01.flac": 3, "02.flac": total}
	d.album(sizes, "01.flac", "02.flac")
	d.chunk(1, []byte("one"), 0, 3)
	data := bytes.Repeat([]byte("x"), total)
	for offset := 0; offset < 3*big; offset += big {
		d.chunk(2, data[offset:offset+big], offset, total)
	}

	d.boot()
	d.receiver.Tick()
	d.receiver.Deliver(context.Background())
	if want := []string{id(1), id(2)}; !slices.Equal(d.calls.resumed, want) {
		t.Fatalf("resume asked for %v, want %v", d.calls.resumed, want)
	}
	_, reply := d.call("GET", id(2)+"/offset", nil, nil)
	resume := int(reply["confirmedOffset"].(float64))
	if resume != big {
		t.Fatalf("offset after restart = %d, want %d", resume, big)
	}
	for resume < total {
		end := min(resume+big, total)
		if status, reply := d.chunk(2, data[resume:end], resume, total); status != 200 {
			t.Fatalf("chunk at %d = %d %v", resume, status, reply)
		}
		resume = end
	}
	got, err := os.ReadFile(filepath.Join(d.music, "Album", "02.flac"))
	if err != nil || !bytes.Equal(got, data) {
		t.Errorf("track has %d bytes, %v", len(got), err)
	}
}

func TestPauseFailsTheWholeAlbum(t *testing.T) {
	d := newDeck(t)
	d.album(map[string]int{"01.flac": 3, "02.flac": 6, "03.flac": 3}, "01.flac", "02.flac", "03.flac")
	d.chunk(1, []byte("one"), 0, 3)
	d.chunk(2, []byte("two"), 0, 6)
	if status, _ := d.call("POST", id(2)+"/pause-notify", strings.NewReader(`{"pausedBy":"SOURCE"}`), nil); status != 200 {
		t.Fatalf("pause = %d", status)
	}
	d.receiver.Deliver(context.Background())
	if want := []string{id(3), id(2)}; !slices.Equal(d.calls.failed, want) {
		t.Errorf("told failed %v, want %v", d.calls.failed, want)
	}
	if got := d.files(d.music); len(got) != 0 {
		t.Errorf("left on card: %v", got)
	}
	if status, reply := d.chunk(2, []byte("two"), 3, 6); status != 404 || reply["code"] != "SESSION_NOT_FOUND" {
		t.Errorf("chunk after failure = %d %v", status, reply)
	}
}

func TestSilentTransferTimesOut(t *testing.T) {
	d := newDeck(t)
	d.album(map[string]int{"01.flac": 3}, "01.flac")
	d.clock = d.clock.Add(time.Minute)
	d.receiver.Tick()
	d.receiver.Deliver(context.Background())
	if len(d.calls.failed) != 1 || len(d.files(d.music)) != 0 {
		t.Errorf("failed %v, files %v", d.calls.failed, d.files(d.music))
	}
}

func TestRefusals(t *testing.T) {
	d := newDeck(t)
	if status := d.album(map[string]int{"a.txt": 1}, "a.txt"); status != 415 {
		t.Errorf("text only folder = %d, want 415", status)
	}
	if status := d.album(map[string]int{"../../x.flac": 1}, "../../x.flac"); status != 400 {
		t.Errorf("escaping path = %d, want 400", status)
	}
	d.album(map[string]int{"01.flac": 3}, "01.flac")
	stranger := map[string]string{"X-Public-Token": d.token("22222222-2222-2222-2222-222222222222")}
	if status, _ := d.call("GET", id(1)+"/offset", nil, stranger); status != 403 {
		t.Errorf("another device = %d, want 403", status)
	}
	if status, _ := d.call("GET", id(1)+"/offset", nil, map[string]string{"X-Public-Token": "a.b.c"}); status != 401 {
		t.Errorf("forged token = %d, want 401", status)
	}
}
