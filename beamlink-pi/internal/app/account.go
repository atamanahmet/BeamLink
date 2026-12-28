// Package app holds the use cases of the Pi peer.
package app

import (
	"sync"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

// StateStore keeps the pairing state.
type StateStore interface {
	Save(domain.State) error
}

// Account is the pairing state shared by the receive port and the Nexus link.
type Account struct {
	mu    sync.Mutex
	state domain.State
	store StateStore
}

// NewAccount wraps a loaded state.
func NewAccount(state domain.State, store StateStore) *Account {
	return &Account{state: state, store: store}
}

// State is a copy of the current state.
func (a *Account) State() domain.State {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.state
}

// SetTokens replaces and saves the tokens.
func (a *Account) SetTokens(tokens domain.Tokens) error {
	a.mu.Lock()
	defer a.mu.Unlock()
	a.state.Tokens = tokens
	return a.store.Save(a.state)
}
