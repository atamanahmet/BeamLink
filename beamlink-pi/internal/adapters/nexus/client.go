// Package nexus talks to the Nexus and calls senders back.
package nexus

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"strconv"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

var (
	_ app.Enrollment = (*Client)(nil)
	_ app.Dialer     = (*Client)(nil)
	_ app.Caller     = (*Client)(nil)
)

const defaultPollInterval = 15 * time.Second

// Client is the outgoing side of the device.
type Client struct {
	Address string
	Pin     string
	Port    int
	Key     *ecdsa.PrivateKey
	// CertFingerprint identifies the receive port certificate.
	CertFingerprint string
	// Account gives the public token. It is nil before joining.
	Account *app.Account
}

// Fingerprint is the SHA-256 of a certificate in hex.
func Fingerprint(der []byte) string {
	sum := sha256.Sum256(der)
	return hex.EncodeToString(sum[:])
}

// pinnedTLS trusts only the server certificate with this fingerprint.
func pinnedTLS(pin string) *tls.Config {
	return &tls.Config{
		MinVersion:         tls.VersionTLS12,
		InsecureSkipVerify: true,
		VerifyConnection: func(cs tls.ConnectionState) error {
			if len(cs.PeerCertificates) == 0 || Fingerprint(cs.PeerCertificates[0].Raw) != pin {
				return errors.New("TLS fingerprint does not match")
			}
			return nil
		},
	}
}

func (c *Client) publicKey() (string, error) {
	spki, err := x509.MarshalPKIXPublicKey(&c.Key.PublicKey)
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(spki), nil
}

func (c *Client) sign(text string) (string, error) {
	digest := sha256.Sum256([]byte(text))
	signature, err := ecdsa.SignASN1(rand.Reader, c.Key, digest[:])
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(signature), nil
}

// localIP is the address this device uses to reach the Nexus. No packet is sent.
func (c *Client) localIP() (string, error) {
	conn, err := net.Dial("udp4", c.Address)
	if err != nil {
		return "", err
	}
	host, _, err := net.SplitHostPort(conn.LocalAddr().String())
	return host, errors.Join(err, conn.Close())
}

type request struct {
	method string
	url    string
	pin    string
	header map[string]string
	body   any
}

// do sends one pinned request. The caller reads and closes the body.
func do(ctx context.Context, r request) (*http.Response, error) {
	var body io.Reader
	if r.body != nil {
		data, err := json.Marshal(r.body)
		if err != nil {
			return nil, err
		}
		body = bytes.NewReader(data)
	}
	out, err := http.NewRequestWithContext(ctx, r.method, r.url, body)
	if err != nil {
		return nil, err
	}
	out.Header.Set("Content-Type", "application/json")
	for name, value := range r.header {
		out.Header.Set(name, value)
	}
	client := &http.Client{
		Transport: &http.Transport{TLSClientConfig: pinnedTLS(r.pin), DisableKeepAlives: true},
		Timeout:   10 * time.Second,
	}
	return client.Do(out)
}

func decode(response *http.Response, into any) error {
	err := json.NewDecoder(io.LimitReader(response.Body, 1<<20)).Decode(into)
	return errors.Join(err, response.Body.Close())
}

func (c *Client) enrollCall(ctx context.Context, path string, body, reply any) error {
	response, err := do(ctx, request{method: http.MethodPost, url: "https://" + c.Address + path, pin: c.Pin, body: body})
	if err != nil {
		return err
	}
	if response.StatusCode != http.StatusOK {
		var answer struct {
			Error string `json:"error"`
		}
		if err := decode(response, &answer); err != nil {
			answer.Error = ""
		}
		return &domain.EnrollError{Status: response.StatusCode, Code: answer.Error}
	}
	return decode(response, reply)
}

// Register announces the device to the Nexus.
func (c *Client) Register(ctx context.Context, name string) (string, time.Duration, error) {
	ip, err := c.localIP()
	if err != nil {
		return "", 0, err
	}
	publicKey, err := c.publicKey()
	if err != nil {
		return "", 0, err
	}
	signature, err := c.sign(domain.RegisterText(publicKey, c.CertFingerprint, c.Port))
	if err != nil {
		return "", 0, err
	}
	var reply struct {
		DeviceID string `json:"deviceId"`
		Interval int    `json:"interval"`
	}
	err = c.enrollCall(ctx, "/api/devices/register", map[string]any{
		"deviceName":     name,
		"ipAddress":      ip,
		"publicKey":      publicKey,
		"tlsFingerprint": c.CertFingerprint,
		"tlsPort":        c.Port,
		"signature":      signature,
	}, &reply)
	interval := time.Duration(reply.Interval) * time.Second
	if interval <= 0 {
		interval = defaultPollInterval
	}
	return reply.DeviceID, interval, err
}

// Tokens runs one challenge and token exchange.
func (c *Client) Tokens(ctx context.Context, deviceID string) (domain.Tokens, error) {
	var challenge struct {
		Challenge string `json:"challenge"`
	}
	var tokens domain.Tokens
	if err := c.enrollCall(ctx, "/api/devices/challenge", map[string]any{"deviceId": deviceID}, &challenge); err != nil {
		return tokens, err
	}
	signature, err := c.sign(domain.TokenText(deviceID, challenge.Challenge, c.CertFingerprint, c.Port, c.Pin))
	if err != nil {
		return tokens, err
	}
	err = c.enrollCall(ctx, "/api/devices/token", map[string]any{
		"deviceId":        deviceID,
		"challenge":       challenge.Challenge,
		"signature":       signature,
		"tlsFingerprint":  c.CertFingerprint,
		"tlsPort":         c.Port,
		"nexusLeafSha256": c.Pin,
	}, &tokens)
	if err == nil && (tokens.AuthToken == "" || tokens.PublicToken == "") {
		err = errors.New("nexus reply has no tokens")
	}
	return tokens, err
}

// Sender looks a device up in the Nexus peer list.
func (c *Client) Sender(ctx context.Context, deviceID string) (domain.Sender, bool, error) {
	response, err := do(ctx, request{
		method: http.MethodGet,
		url:    "https://" + c.Address + "/api/nexus/peers",
		pin:    c.Pin,
		header: map[string]string{"X-Auth-Token": c.Account.State().Tokens.PublicToken},
	})
	if err != nil {
		return domain.Sender{}, false, err
	}
	if response.StatusCode != http.StatusOK {
		return domain.Sender{}, false, errors.Join(errors.New("peer list answered "+strconv.Itoa(response.StatusCode)), response.Body.Close())
	}
	var list struct {
		Peers []struct {
			ID          string `json:"id"`
			IP          string `json:"ipAddress"`
			Port        int    `json:"tlsPort"`
			Fingerprint string `json:"tlsFingerprint"`
		} `json:"peers"`
	}
	if err := decode(response, &list); err != nil {
		return domain.Sender{}, false, err
	}
	for _, p := range list.Peers {
		if p.ID == deviceID {
			return domain.Sender{ID: p.ID, IP: p.IP, Port: p.Port, Fingerprint: p.Fingerprint}, true, nil
		}
	}
	return domain.Sender{}, false, nil
}

func (c *Client) notify(ctx context.Context, to domain.Sender, path string, body any) (int, error) {
	tokens := c.Account.State().Tokens
	response, err := do(ctx, request{
		method: http.MethodPost,
		url:    "https://" + net.JoinHostPort(to.IP, strconv.Itoa(to.Port)) + "/api/transfers/" + path,
		pin:    to.Fingerprint,
		header: map[string]string{"X-Public-Token": tokens.PublicToken, "X-Public-Id": tokens.PublicID},
		body:   body,
	})
	if err != nil {
		return 0, err
	}
	return response.StatusCode, response.Body.Close()
}

// FailNotify tells a sender that a file failed.
func (c *Client) FailNotify(ctx context.Context, to domain.Sender, fileID, reason string) error {
	status, err := c.notify(ctx, to, fileID+"/fail-notify", map[string]string{"reason": reason})
	if err == nil && status != http.StatusOK {
		err = errors.New("sender answered " + strconv.Itoa(status))
	}
	return err
}

// ResumeNotify asks a sender to continue a file.
func (c *Client) ResumeNotify(ctx context.Context, to domain.Sender, fileID string) error {
	status, err := c.notify(ctx, to, fileID+"/resume-notify", nil)
	switch {
	case err != nil:
		return err
	case status == http.StatusConflict:
		return app.ErrTransferOver
	case status != http.StatusOK:
		return errors.New("sender answered " + strconv.Itoa(status))
	default:
		return nil
	}
}
