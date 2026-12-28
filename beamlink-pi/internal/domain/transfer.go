package domain

import "time"

const (
	// MaxChunk is the largest chunk a sender may send.
	MaxChunk = 8 << 20
	// SyncEvery is how often received bytes are forced to the card.
	SyncEvery = 8 << 20
	// idleLimit is how long a transfer may get no bytes.
	idleLimit = time.Minute
	// recoverWindow is how long the sender is asked to resume after a restart.
	recoverWindow = 10 * time.Minute
	// askEvery is the time between two resume requests.
	askEvery = 30 * time.Second
)

// Sender is how to call back the device that sends.
type Sender struct {
	ID          string `json:"id"`
	IP          string `json:"ip"`
	Port        int    `json:"port"`
	Fingerprint string `json:"fingerprint"`
}

// File is one file of a transfer. Path is relative to the destination folder.
type File struct {
	ID   string      `json:"id"`
	Path string      `json:"path"`
	Size int64       `json:"size"`
	Dest Destination `json:"dest"`
}

// Group is a single file, a batch or a folder. It succeeds or fails as a whole.
type Group struct {
	ID     string `json:"id"`
	Sender Sender `json:"sender"`
	Files  []File `json:"files"`
}

// RecoveredOffset is where to continue after a restart. Bytes near the end may
// not have reached the card or may not be verified, so they are sent again.
func RecoveredOffset(length int64) int64 {
	return max(0, length-SyncEvery-MaxChunk)
}

// Verdict says what to do with a waiting transfer. The zero value is unset.
type Verdict int

const (
	// Wait leaves the transfer alone.
	Wait Verdict = iota + 1
	// Ask requests the sender to resume.
	Ask
	// Fail gives the transfer up.
	Fail
)

// Judge decides for a transfer that has no chunk in progress. After a restart
// lastByte is the restart time and recovering is true until a chunk arrives.
func Judge(now, lastByte, lastAsk time.Time, recovering bool) Verdict {
	quiet := now.Sub(lastByte)
	switch {
	case !recovering && quiet >= idleLimit:
		return Fail
	case recovering && quiet >= recoverWindow:
		return Fail
	case recovering && now.Sub(lastAsk) >= askEvery:
		return Ask
	default:
		return Wait
	}
}

// Failure is an error answered to a sender.
type Failure struct {
	Status   int
	Code     string
	Detail   string
	Expected *int64
}

func (f *Failure) Error() string {
	return f.Code + ": " + f.Detail
}
