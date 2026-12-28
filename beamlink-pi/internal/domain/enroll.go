package domain

import (
	"encoding/hex"
	"errors"
	"fmt"
	"strconv"
	"strings"
	"time"
)

const (
	maxSlowDown = 60 * time.Second
	maxBackoff  = 30 * time.Second
)

// EnrollError is an error answer of the enrollment calls.
type EnrollError struct {
	Status int
	Code   string
}

func (e *EnrollError) Error() string {
	return fmt.Sprintf("nexus answered %d %s", e.Status, e.Code)
}

// NextPoll gives the wait before the next token poll, or false to give up.
func NextPoll(err error, interval time.Duration, grantRetried bool) (time.Duration, bool) {
	var answer *EnrollError
	if !errors.As(err, &answer) {
		return min(interval*2, maxBackoff), true
	}
	switch {
	case answer.Code == "slow_down":
		return min(interval+5*time.Second, maxSlowDown), true
	case answer.Code == "authorization_pending":
		return interval, true
	case answer.Status == 429 || answer.Status >= 500:
		return min(interval*2, maxBackoff), true
	case answer.Code == "invalid_grant" && !grantRetried:
		return interval, true
	default:
		return 0, false
	}
}

// RegisterText is the text signed to register.
func RegisterText(publicKey, fingerprint string, port int) string {
	return "beamlink-register-v1\n" + publicKey + "\n" + fingerprint + "\n" + strconv.Itoa(port)
}

// TokenText is the text signed to get tokens.
func TokenText(deviceID, challenge, fingerprint string, port int, nexusPin string) string {
	return "beamlink-token-v2\n" + deviceID + "\n" + challenge + "\n" + fingerprint +
		"\n" + strconv.Itoa(port) + "\n" + nexusPin
}

// CanonicalPin accepts a fingerprint with colons, spaces or capitals.
func CanonicalPin(input string) (string, error) {
	pin := strings.ToLower(strings.NewReplacer(":", "", " ", "").Replace(input))
	if decoded, err := hex.DecodeString(pin); err != nil || len(decoded) != 32 {
		return "", errors.New("fingerprint must be 64 hex characters")
	}
	return pin, nil
}
