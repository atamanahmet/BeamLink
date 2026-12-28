package nexus

import (
	"bufio"
	"context"
	"crypto/rand"
	"crypto/sha1"
	"crypto/tls"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"math"
	"net"
	"net/http"
	"sync"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
)

const (
	opText  = 0x1
	opClose = 0x8
	opPing  = 0x9
	opPong  = 0xA

	websocketGUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
	readTimeout   = 45 * time.Second
	writeTimeout  = 10 * time.Second
)

// websocket is the client side of RFC 6455, only what the Nexus link needs.
type websocket struct {
	conn   net.Conn
	reader *bufio.Reader
	writes sync.Mutex
	client *Client
}

// Dial opens the device link.
func (c *Client) Dial(ctx context.Context, authToken string) (app.Link, error) {
	dialer := &tls.Dialer{NetDialer: &net.Dialer{Timeout: writeTimeout}, Config: pinnedTLS(c.Pin)}
	conn, err := dialer.DialContext(ctx, "tcp", c.Address)
	if err != nil {
		return nil, err
	}
	socket, err := c.upgrade(conn, authToken)
	if err != nil {
		return nil, errors.Join(err, conn.Close())
	}
	return socket, nil
}

func (c *Client) upgrade(conn net.Conn, authToken string) (*websocket, error) {
	nonce := make([]byte, 16)
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	key := base64.StdEncoding.EncodeToString(nonce)
	request, err := http.NewRequest(http.MethodGet, "https://"+c.Address+"/ws/devices", nil)
	if err != nil {
		return nil, err
	}
	request.Header.Set("Connection", "Upgrade")
	request.Header.Set("Upgrade", "websocket")
	request.Header.Set("Sec-WebSocket-Version", "13")
	request.Header.Set("Sec-WebSocket-Key", key)
	request.Header.Set("X-Auth-Token", authToken)
	if err := conn.SetDeadline(time.Now().Add(writeTimeout)); err != nil {
		return nil, err
	}
	if err := request.Write(conn); err != nil {
		return nil, err
	}
	reader := bufio.NewReader(conn)
	response, err := http.ReadResponse(reader, request)
	if err != nil {
		return nil, err
	}
	switch {
	case response.StatusCode == http.StatusUnauthorized || response.StatusCode == http.StatusForbidden:
		return nil, app.ErrLoginLost
	case response.StatusCode != http.StatusSwitchingProtocols:
		return nil, fmt.Errorf("websocket refused with %d", response.StatusCode)
	case response.Header.Get("Sec-WebSocket-Accept") != acceptKey(key):
		return nil, errors.New("websocket accept key is wrong")
	}
	return &websocket{conn: conn, reader: reader, client: c}, conn.SetDeadline(time.Time{})
}

func acceptKey(key string) string {
	sum := sha1.Sum([]byte(key + websocketGUID))
	return base64.StdEncoding.EncodeToString(sum[:])
}

func (w *websocket) send(kind string, payload map[string]any) error {
	payload["peerVersion"] = int64(math.MaxInt64)
	data, err := json.Marshal(map[string]any{"type": kind, "payload": payload})
	if err != nil {
		return err
	}
	return w.write(opText, data)
}

// Announce sends the current address.
func (w *websocket) Announce() error {
	ip, err := w.client.localIP()
	if err != nil {
		return err
	}
	return w.send("STATUS_UPDATE", map[string]any{"ipAddress": ip})
}

// Heartbeat keeps the device online and checks that the Nexus still answers.
func (w *websocket) Heartbeat() error {
	if err := w.send("HEARTBEAT", map[string]any{}); err != nil {
		return err
	}
	return w.write(opPing, nil)
}

// write sends one final frame. Client frames must be masked.
func (w *websocket) write(opcode byte, payload []byte) error {
	frame := []byte{0x80 | opcode}
	switch size := len(payload); {
	case size < 126:
		frame = append(frame, 0x80|byte(size))
	case size <= 0xFFFF:
		frame = binary.BigEndian.AppendUint16(append(frame, 0x80|126), uint16(size))
	default:
		return errors.New("websocket message too large")
	}
	mask := make([]byte, 4)
	if _, err := rand.Read(mask); err != nil {
		return err
	}
	frame = append(frame, mask...)
	for i, b := range payload {
		frame = append(frame, b^mask[i%4])
	}
	w.writes.Lock()
	defer w.writes.Unlock()
	if err := w.conn.SetWriteDeadline(time.Now().Add(writeTimeout)); err != nil {
		return err
	}
	_, err := w.conn.Write(frame)
	return err
}

// Read answers pings and discards all messages until the connection ends.
func (w *websocket) Read() error {
	for {
		if err := w.conn.SetReadDeadline(time.Now().Add(readTimeout)); err != nil {
			return err
		}
		var head [2]byte
		if _, err := io.ReadFull(w.reader, head[:]); err != nil {
			return err
		}
		opcode := head[0] & 0x0F
		size, err := w.payloadSize(head[1])
		if err != nil {
			return err
		}
		switch opcode {
		case opClose:
			return errors.New("nexus closed the connection")
		case opPing:
			if size > 125 {
				return errors.New("websocket ping too large")
			}
			payload := make([]byte, size)
			if _, err := io.ReadFull(w.reader, payload); err != nil {
				return err
			}
			if err := w.write(opPong, payload); err != nil {
				return err
			}
		default:
			if _, err := io.CopyN(io.Discard, w.reader, size); err != nil {
				return err
			}
		}
	}
}

func (w *websocket) payloadSize(second byte) (int64, error) {
	if second&0x80 != 0 {
		return 0, errors.New("server frame is masked")
	}
	switch size := second & 0x7F; size {
	case 126:
		var extended uint16
		err := binary.Read(w.reader, binary.BigEndian, &extended)
		return int64(extended), err
	case 127:
		var extended uint64
		if err := binary.Read(w.reader, binary.BigEndian, &extended); err != nil {
			return 0, err
		}
		if extended > 16<<20 {
			return 0, errors.New("websocket frame too large")
		}
		return int64(extended), nil
	default:
		return int64(size), nil
	}
}

// Close drops the connection, which ends Read.
func (w *websocket) Close() {
	if err := w.conn.Close(); err != nil && !errors.Is(err, net.ErrClosed) {
		log.Printf("close: %v", err)
	}
}
