package app

import (
	"context"
	"errors"
	"log"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

const heartbeatInterval = 15 * time.Second

// ErrLoginLost means the Nexus refused the stored token.
var ErrLoginLost = errors.New("nexus refused the login")

// Link is an open connection to the Nexus.
type Link interface {
	Announce() error
	Heartbeat() error
	// Read blocks until the connection ends.
	Read() error
	Close()
}

// Dialer opens links and renews tokens.
type Dialer interface {
	Dial(ctx context.Context, authToken string) (Link, error)
	Tokens(ctx context.Context, deviceID string) (domain.Tokens, error)
}

// Presence keeps the device online in the Nexus.
type Presence struct {
	nexus   Dialer
	account *Account
	wake    <-chan struct{}
	plan    domain.RetryPlan
}

// NewPresence builds the presence loop. A wake signal restarts the quick retries.
func NewPresence(nexus Dialer, account *Account, wake <-chan struct{}) *Presence {
	return &Presence{nexus: nexus, account: account, wake: wake}
}

// Run stays online until the context ends.
func (p *Presence) Run(ctx context.Context) {
	for {
		err := p.session(ctx)
		if ctx.Err() != nil {
			return
		}
		log.Printf("offline: %v", err)
		if errors.Is(err, ErrLoginLost) {
			if err := p.refresh(ctx); err != nil {
				log.Printf("token refresh: %v", err)
				p.plan.Silence()
			}
		}
		if p.pause(ctx) != nil {
			return
		}
	}
}

func (p *Presence) pause(ctx context.Context) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-p.wake:
		p.plan.Reset()
		return Sleep(ctx, p.plan.Next())
	case <-time.After(p.plan.Next()):
		return nil
	}
}

// session holds one link until it breaks.
func (p *Presence) session(ctx context.Context) error {
	if !time.Now().Before(domain.RefreshAt(p.account.State().Tokens)) {
		if err := p.refresh(ctx); err != nil {
			log.Printf("token refresh: %v", err)
		}
	}
	link, err := p.nexus.Dial(ctx, p.account.State().Tokens.AuthToken)
	if err != nil {
		return err
	}
	if err := link.Announce(); err != nil {
		link.Close()
		return err
	}
	log.Print("online")
	p.plan.Reset()

	lost := make(chan error, 1)
	go func() { lost <- link.Read() }()
	err = p.hold(ctx, link, lost)
	link.Close()
	if err != nil {
		<-lost
		return err
	}
	return errors.New("nexus connection lost")
}

// hold sends heartbeats. It returns nil when the reader has already ended.
func (p *Presence) hold(ctx context.Context, link Link, lost <-chan error) error {
	heartbeat := time.NewTicker(heartbeatInterval)
	defer heartbeat.Stop()
	renew := time.NewTimer(p.untilRefresh())
	defer renew.Stop()
	for {
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-lost:
			return nil
		case <-p.wake:
		case <-renew.C:
			if err := p.refresh(ctx); err != nil {
				log.Printf("token refresh: %v", err)
			}
			renew.Reset(p.untilRefresh())
		case <-heartbeat.C:
			if err := link.Heartbeat(); err != nil {
				return err
			}
		}
	}
}

func (p *Presence) untilRefresh() time.Duration {
	return max(time.Until(domain.RefreshAt(p.account.State().Tokens)), time.Hour)
}

func (p *Presence) refresh(ctx context.Context) error {
	tokens, err := p.nexus.Tokens(ctx, p.account.State().Tokens.DeviceID)
	if err != nil {
		return err
	}
	return p.account.SetTokens(tokens)
}
