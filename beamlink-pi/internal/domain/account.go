// Package domain holds the rules of the Pi peer. It does no I/O.
package domain

import (
	"encoding/base64"
	"encoding/json"
	"strings"
	"time"
)

// RefreshMargin is how long before expiry a token is renewed.
const RefreshMargin = 7 * 24 * time.Hour

// Tokens is what the Nexus gives an approved device.
type Tokens struct {
	DeviceID       string `json:"deviceId"`
	PublicID       string `json:"publicId"`
	AuthToken      string `json:"authToken"`
	PublicToken    string `json:"publicToken"`
	NexusPublicKey string `json:"nexusPublicKey"`
	ApprovedName   string `json:"approvedName"`
}

// State is everything kept about the pairing with one Nexus.
type State struct {
	Nexus      string `json:"nexus"`
	Pin        string `json:"pin"`
	Port       int    `json:"port"`
	Music      string `json:"music"`
	Animations string `json:"animations"`
	Tokens     Tokens `json:"tokens"`
}

// RefreshAt is the time the first of the two tokens needs a new one.
func RefreshAt(t Tokens) time.Time {
	first := expiry(t.AuthToken)
	if public := expiry(t.PublicToken); public.Before(first) {
		first = public
	}
	return first.Add(-RefreshMargin)
}

// expiry reads the exp claim. An unreadable token counts as expired.
func expiry(token string) time.Time {
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return time.Time{}
	}
	payload, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return time.Time{}
	}
	var claims struct {
		Exp int64 `json:"exp"`
	}
	if json.Unmarshal(payload, &claims) != nil {
		return time.Time{}
	}
	return time.Unix(claims.Exp, 0)
}
