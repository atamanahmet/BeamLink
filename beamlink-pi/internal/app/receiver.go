package app

import (
	"context"
	"errors"
	"log"
	"sync"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

const (
	finishedMemory = 10 * time.Minute
	tickEvery      = 5 * time.Second
)

// Staging holds the files of unfinished transfers on disk.
type Staging interface {
	Create(domain.Group) error
	Load() ([]Staged, error)
	// Append writes to a file at an offset.
	Append(groupID, fileID string, offset int64) (Part, error)
	Finish(groupID, fileID string) error
	Publish(domain.Group) error
	Remove(groupID string) error
	// Free is the space left for new files.
	Free() (int64, error)
}

// Part is an open partial file.
type Part interface {
	Write([]byte) (int, error)
	// Keep closes the file with the written bytes.
	Keep() error
	// Drop closes the file and removes the written bytes.
	Drop() error
}

// Staged is a transfer found on disk after a restart.
type Staged struct {
	Group      domain.Group
	Publishing bool
	Done       map[string]bool
	Length     map[string]int64
}

// Caller tells a sender what happened.
type Caller interface {
	FailNotify(ctx context.Context, to domain.Sender, fileID, reason string) error
	// ResumeNotify returns ErrTransferOver when the sender no longer has it open.
	ResumeNotify(ctx context.Context, to domain.Sender, fileID string) error
}

type file struct {
	domain.File
	offset int64
	done   bool
	busy   bool
}

type group struct {
	info       domain.Group
	files      []*file
	lastByte   time.Time
	lastAsk    time.Time
	recovering bool
}

func (g *group) file(id string) *file {
	for _, f := range g.files {
		if f.ID == id {
			return f
		}
	}
	return nil
}

func (g *group) busy() bool {
	for _, f := range g.files {
		if f.busy {
			return true
		}
	}
	return false
}

func (g *group) complete() bool {
	for _, f := range g.files {
		if !f.done {
			return false
		}
	}
	return true
}

type finished struct {
	sender string
	size   int64
	at     time.Time
}

type call struct {
	to     domain.Sender
	group  string
	fileID string
	// reason is set for a failure and empty for a resume request.
	reason string
	done   bool
}

// Receiver owns every unfinished transfer.
type Receiver struct {
	staging Staging
	caller  Caller
	reserve int64
	now     func() time.Time

	mu       sync.Mutex
	groups   map[string]*group
	byFile   map[string]*group
	finished map[string]finished
	calls    []call
	kick     chan struct{}
}

// NewReceiver builds a receiver that keeps reserve bytes of the card free.
func NewReceiver(staging Staging, caller Caller, reserve int64, now func() time.Time) *Receiver {
	return &Receiver{
		staging:  staging,
		caller:   caller,
		reserve:  reserve,
		now:      now,
		groups:   map[string]*group{},
		byFile:   map[string]*group{},
		finished: map[string]finished{},
		kick:     make(chan struct{}, 1),
	}
}

func (r *Receiver) add(g *group) {
	r.groups[g.info.ID] = g
	for _, f := range g.files {
		r.byFile[f.ID] = g
	}
}

func (r *Receiver) wakeUp() {
	select {
	case r.kick <- struct{}{}:
	default:
	}
}

// Register accepts a new transfer.
func (r *Receiver) Register(info domain.Group) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	if err := r.check(info); err != nil {
		return err
	}
	if err := r.staging.Create(info); err != nil {
		log.Printf("register %s: %v", info.ID, err)
		return &domain.Failure{Status: 500, Code: "IO_ERROR", Detail: "cannot store the transfer"}
	}
	g := &group{info: info, lastByte: r.now()}
	for _, f := range info.Files {
		g.files = append(g.files, &file{File: f})
	}
	r.add(g)
	for _, f := range g.files {
		if f.Size == 0 {
			if err := r.finishFile(g, f); err != nil {
				return err
			}
		}
	}
	log.Printf("receiving %d file(s)", len(g.files))
	r.wakeUp()
	return nil
}

func (r *Receiver) check(info domain.Group) error {
	taken := &domain.Failure{Status: 409, Code: "TRANSFER_ID_TAKEN", Detail: "transfer id already used"}
	if _, ok := r.groups[info.ID]; ok {
		return taken
	}
	seen := map[string]bool{}
	var need int64
	for _, f := range info.Files {
		if _, ok := r.byFile[f.ID]; ok || seen[f.ID] {
			return taken
		}
		if _, ok := r.finished[f.ID]; ok {
			return taken
		}
		seen[f.ID] = true
		if f.Dest != domain.Skip {
			need += f.Size
		}
	}
	for _, g := range r.groups {
		for _, f := range g.files {
			if !f.done && f.Dest != domain.Skip {
				need += f.Size - f.offset
			}
		}
	}
	free, err := r.staging.Free()
	if err != nil || need < 0 || need > free-r.reserve {
		return &domain.Failure{Status: 507, Code: "INSUFFICIENT_DISK", Detail: "not enough free space"}
	}
	return nil
}

// Offset is the number of confirmed bytes of a file.
func (r *Receiver) Offset(fileID, senderID string) (int64, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if done, ok := r.finished[fileID]; ok && done.sender == senderID {
		return done.size, nil
	}
	_, f, err := r.find(fileID, senderID)
	if err != nil {
		return 0, err
	}
	return f.offset, nil
}

func (r *Receiver) find(fileID, senderID string) (*group, *file, error) {
	g, ok := r.byFile[fileID]
	if !ok {
		return nil, nil, &domain.Failure{Status: 404, Code: "SESSION_NOT_FOUND", Detail: "unknown transfer"}
	}
	if g.info.Sender.ID != senderID {
		return nil, nil, &domain.Failure{Status: 403, Code: "FORBIDDEN", Detail: "access denied"}
	}
	return g, g.file(fileID), nil
}

// Abort fails the whole transfer of a file on the sender's word. The named file
// is told back only when the sender still holds it open.
func (r *Receiver) Abort(fileID, senderID, reason string, senderStillOpen bool) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	if _, ok := r.byFile[fileID]; !ok {
		return nil
	}
	g, _, err := r.find(fileID, senderID)
	if err != nil {
		return err
	}
	skip := fileID
	if senderStillOpen {
		skip = ""
	}
	r.fail(g, reason, skip)
	return nil
}

// fail drops a transfer and queues the notices, the file in progress last.
func (r *Receiver) fail(g *group, reason, skip string) {
	var started []call
	for _, f := range g.files {
		delete(r.byFile, f.ID)
		if f.done || f.ID == skip {
			continue
		}
		notice := call{to: g.info.Sender, group: g.info.ID, fileID: f.ID, reason: reason}
		if f.busy || f.offset > 0 {
			started = append(started, notice)
			continue
		}
		r.calls = append(r.calls, notice)
	}
	r.calls = append(r.calls, started...)
	delete(r.groups, g.info.ID)
	if err := r.staging.Remove(g.info.ID); err != nil {
		log.Printf("remove %s: %v", g.info.ID, err)
	}
	log.Printf("transfer failed: %s", reason)
	r.wakeUp()
}

// finishFile marks one file complete and publishes the transfer when all are.
func (r *Receiver) finishFile(g *group, f *file) error {
	if err := r.staging.Finish(g.info.ID, f.ID); err != nil {
		log.Printf("finish %s: %v", f.Path, err)
		r.fail(g, "WRITE_ERROR", "")
		return &domain.Failure{Status: 500, Code: "IO_ERROR", Detail: "cannot store the file"}
	}
	f.done, f.offset = true, f.Size
	if !g.complete() {
		return nil
	}
	if err := r.staging.Publish(g.info); err != nil {
		log.Printf("publish %s: %v", g.info.ID, err)
		r.fail(g, "WRITE_ERROR", "")
		return &domain.Failure{Status: 500, Code: "IO_ERROR", Detail: "cannot store the files"}
	}
	for _, done := range g.files {
		delete(r.byFile, done.ID)
		r.finished[done.ID] = finished{sender: g.info.Sender.ID, size: done.Size, at: r.now()}
	}
	delete(r.groups, g.info.ID)
	log.Printf("received %d file(s)", len(g.files))
	return nil
}

// Recover reloads the transfers that were open before a restart.
func (r *Receiver) Recover() error {
	staged, err := r.staging.Load()
	if err != nil {
		return err
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	for _, s := range staged {
		g := &group{info: s.Group, lastByte: r.now(), recovering: true}
		for _, info := range s.Group.Files {
			f := &file{File: info, done: s.Done[info.ID]}
			if f.done {
				f.offset = f.Size
			} else if info.Dest != domain.Skip {
				f.offset = min(domain.RecoveredOffset(s.Length[info.ID]), f.Size)
			}
			g.files = append(g.files, f)
		}
		if s.Publishing || g.complete() {
			if err := r.staging.Publish(s.Group); err != nil {
				log.Printf("publish %s: %v", s.Group.ID, err)
			}
			continue
		}
		r.add(g)
		log.Printf("recovered a transfer of %d file(s)", len(g.files))
	}
	return nil
}

// Tick fails silent transfers and asks senders to resume recovered ones.
func (r *Receiver) Tick() {
	r.mu.Lock()
	defer r.mu.Unlock()
	now := r.now()
	for id, done := range r.finished {
		if now.Sub(done.at) > finishedMemory {
			delete(r.finished, id)
		}
	}
	for _, g := range r.groups {
		if g.busy() {
			continue
		}
		switch domain.Judge(now, g.lastByte, g.lastAsk, g.recovering) {
		case domain.Fail:
			r.fail(g, "TIMED_OUT", "")
		case domain.Ask:
			g.lastAsk = now
			for _, f := range g.files {
				r.calls = append(r.calls, call{to: g.info.Sender, group: g.info.ID, fileID: f.ID, done: f.done})
			}
		case domain.Wait:
		}
	}
}

// Deliver sends the queued notices to senders.
func (r *Receiver) Deliver(ctx context.Context) {
	for ctx.Err() == nil {
		r.mu.Lock()
		if len(r.calls) == 0 {
			r.mu.Unlock()
			return
		}
		next := r.calls[0]
		r.calls = r.calls[1:]
		r.mu.Unlock()
		r.send(ctx, next)
	}
}

func (r *Receiver) send(ctx context.Context, c call) {
	if c.reason != "" {
		if err := r.caller.FailNotify(ctx, c.to, c.fileID, c.reason); err != nil {
			log.Printf("fail notice: %v", err)
		}
		return
	}
	err := r.caller.ResumeNotify(ctx, c.to, c.fileID)
	if err == nil {
		return
	}
	if !errors.Is(err, ErrTransferOver) {
		log.Printf("resume notice: %v", err)
		return
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	if g, ok := r.groups[c.group]; ok && !c.done {
		r.fail(g, "SENDER_GAVE_UP", c.fileID)
	}
}

// Run delivers notices and watches open transfers. With none open it only waits.
func (r *Receiver) Run(ctx context.Context) {
	for {
		r.Deliver(ctx)
		r.mu.Lock()
		open := len(r.groups)+len(r.finished) > 0
		r.mu.Unlock()
		var tick <-chan time.Time
		if open {
			tick = time.After(tickEvery)
		}
		select {
		case <-ctx.Done():
			return
		case <-r.kick:
		case <-tick:
			r.Tick()
		}
	}
}
