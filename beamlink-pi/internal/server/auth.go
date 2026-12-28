// Package server is the HTTPS receive port.
package server

import (
	"crypto"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"strings"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

var errToken = errors.New("invalid peer token")

// verifyToken checks a sender token and gives the sender device id.
func verifyToken(token, publicID, nexusKey string, now time.Time) (string, error) {
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return "", errToken
	}
	var header struct {
		Algorithm string `json:"alg"`
	}
	var claims struct {
		Issuer   string `json:"iss"`
		Subject  string `json:"sub"`
		Type     string `json:"type"`
		PublicID string `json:"publicId"`
		Expires  int64  `json:"exp"`
	}
	for i, into := range []any{&header, &claims} {
		data, err := base64.RawURLEncoding.DecodeString(parts[i])
		if err != nil || json.Unmarshal(data, into) != nil {
			return "", errToken
		}
	}
	der, err := base64.StdEncoding.DecodeString(nexusKey)
	if err != nil {
		return "", errToken
	}
	parsed, err := x509.ParsePKIXPublicKey(der)
	if err != nil {
		return "", errToken
	}
	key, ok := parsed.(*rsa.PublicKey)
	signature, err := base64.RawURLEncoding.DecodeString(parts[2])
	if !ok || err != nil || header.Algorithm != "RS256" {
		return "", errToken
	}
	digest := sha256.Sum256([]byte(parts[0] + "." + parts[1]))
	if rsa.VerifyPKCS1v15(key, crypto.SHA256, digest[:], signature) != nil {
		return "", errToken
	}
	if claims.Issuer != "beamlink-nexus" || claims.Type != "DEVICE_PUBLIC" || claims.PublicID != publicID ||
		now.Unix() >= claims.Expires || !domain.ValidID(claims.Subject) {
		return "", errToken
	}
	return claims.Subject, nil
}

// localAddress is true for private, link local and loopback callers.
func localAddress(r *http.Request) bool {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return false
	}
	ip := net.ParseIP(host)
	return ip != nil && (ip.IsPrivate() || ip.IsLinkLocalUnicast() || ip.IsLoopback())
}
