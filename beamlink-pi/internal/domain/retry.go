package domain

import "time"

// SilentRetry is the wait between tries once the quick tries are used up.
const SilentRetry = time.Hour

// RetryPlan gives a few quick retries, then one per hour.
type RetryPlan struct {
	used int
}

func quickDelays() []time.Duration {
	return []time.Duration{5 * time.Second, 10 * time.Second, 30 * time.Second, time.Minute, 2 * time.Minute}
}

// Next is the wait before the next try.
func (p *RetryPlan) Next() time.Duration {
	delays := quickDelays()
	if p.used >= len(delays) {
		return SilentRetry
	}
	p.used++
	return delays[p.used-1]
}

// Reset starts the quick tries again.
func (p *RetryPlan) Reset() {
	p.used = 0
}

// Silence skips to the hourly tries.
func (p *RetryPlan) Silence() {
	p.used = len(quickDelays())
}
