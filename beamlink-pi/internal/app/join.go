package app

import (
	"context"
	"errors"
	"log"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

// Enrollment registers a device and fetches its tokens.
type Enrollment interface {
	Register(ctx context.Context, name string) (deviceID string, interval time.Duration, err error)
	Tokens(ctx context.Context, deviceID string) (domain.Tokens, error)
}

// Join registers, then polls until the admin approves or rejects the device.
func Join(ctx context.Context, nexus Enrollment, name string, wait func(context.Context, time.Duration) error) (domain.Tokens, error) {
	deviceID, interval, err := nexus.Register(ctx, name)
	if err != nil {
		return domain.Tokens{}, err
	}
	log.Print("registered, approve this device in the Nexus")
	grantRetried := false
	for {
		tokens, err := nexus.Tokens(ctx, deviceID)
		if err == nil {
			return tokens, nil
		}
		if ctx.Err() != nil {
			return domain.Tokens{}, ctx.Err()
		}
		next, retry := domain.NextPoll(err, interval, grantRetried)
		if !retry {
			return domain.Tokens{}, err
		}
		var answer *domain.EnrollError
		grantRetried = grantRetried || errors.As(err, &answer) && answer.Code == "invalid_grant"
		interval = next
		if err := wait(ctx, interval); err != nil {
			return domain.Tokens{}, err
		}
	}
}

// Sleep waits for the duration or until the context ends.
func Sleep(ctx context.Context, d time.Duration) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(d):
		return nil
	}
}
