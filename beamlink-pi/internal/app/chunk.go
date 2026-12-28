package app

import (
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"io"
	"log"
	"strings"
	"syscall"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

// ErrTransferOver means the sender has no open transfer with that id.
var ErrTransferOver = errors.New("sender has no open transfer")

// Ack is the answer to a chunk.
type Ack struct {
	ConfirmedOffset int64 `json:"confirmedOffset"`
	Complete        bool  `json:"complete"`
}

// Chunk is one piece of a file.
type Chunk struct {
	FileID   string
	SenderID string
	Offset   int64
	Length   int64
	SHA256   string
	Body     io.Reader
}

// writeRecorder remembers a disk error so it is not taken for a network one.
type writeRecorder struct {
	to  io.Writer
	err error
}

func (w *writeRecorder) Write(p []byte) (int, error) {
	n, err := w.to.Write(p)
	if err != nil {
		w.err = err
	}
	return n, err
}

// claim checks a chunk and reserves its file. A nil file means the answer is ready.
func (r *Receiver) claim(c Chunk) (*group, *file, Ack, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if done, ok := r.finished[c.FileID]; ok && done.sender == c.SenderID {
		return nil, nil, Ack{done.size, true}, nil
	}
	g, f, err := r.find(c.FileID, c.SenderID)
	if err != nil {
		return nil, nil, Ack{}, err
	}
	switch {
	case c.Length <= 0 || c.Length > domain.MaxChunk || c.Offset < 0 || c.Offset+c.Length > f.Size:
		return nil, nil, Ack{}, &domain.Failure{Status: 400, Code: "INVALID_CHUNK_LENGTH", Detail: "chunk out of bounds"}
	case c.SHA256 == "":
		return nil, nil, Ack{}, &domain.Failure{Status: 400, Code: "MISSING_CHUNK_SHA256", Detail: "X-Chunk-SHA256 header required"}
	case f.busy:
		return nil, nil, Ack{}, &domain.Failure{Status: 409, Code: "RECEIVE_IN_PROGRESS", Detail: "this file is being written"}
	case c.Offset != f.offset && c.Offset+c.Length <= f.offset:
		return nil, nil, Ack{f.offset, f.done}, nil
	case c.Offset != f.offset:
		expected := f.offset
		return nil, nil, Ack{}, &domain.Failure{Status: 409, Code: "OFFSET_MISMATCH", Detail: "unexpected offset", Expected: &expected}
	}
	f.busy = true
	g.recovering = false
	g.lastByte = r.now()
	return g, f, Ack{}, nil
}

// Chunk streams one chunk to disk while hashing it.
func (r *Receiver) Chunk(c Chunk) (Ack, error) {
	g, f, ack, err := r.claim(c)
	if f == nil {
		return ack, err
	}
	part, err := r.write(g.info.ID, f.File, c)

	r.mu.Lock()
	defer r.mu.Unlock()
	f.busy = false
	g.lastByte = r.now()
	if r.groups[g.info.ID] != g {
		if part != nil {
			err = errors.Join(err, part.Drop())
		}
		return Ack{}, &domain.Failure{Status: 404, Code: "SESSION_NOT_FOUND", Detail: "transfer was dropped"}
	}
	if err == nil && part != nil {
		err = part.Keep()
		part = nil
		if err != nil {
			err = &diskError{err}
		}
	}
	if err != nil {
		if part != nil {
			err = errors.Join(err, part.Drop())
		}
		return Ack{}, r.reject(g, err)
	}
	f.offset += c.Length
	if f.offset < f.Size {
		return Ack{f.offset, false}, nil
	}
	if err := r.finishFile(g, f); err != nil {
		return Ack{}, err
	}
	return Ack{f.Size, true}, nil
}

type diskError struct{ err error }

func (e *diskError) Error() string { return e.err.Error() }
func (e *diskError) Unwrap() error { return e.err }

// reject maps a chunk error. A disk error fails the whole transfer.
func (r *Receiver) reject(g *group, err error) error {
	var disk *diskError
	if errors.As(err, &disk) {
		log.Printf("write: %v", err)
		if errors.Is(err, syscall.ENOSPC) {
			r.fail(g, "INSUFFICIENT_DISK", "")
			return &domain.Failure{Status: 507, Code: "INSUFFICIENT_DISK", Detail: "not enough free space"}
		}
		r.fail(g, "WRITE_ERROR", "")
		return &domain.Failure{Status: 500, Code: "IO_ERROR", Detail: "cannot store the file"}
	}
	var failure *domain.Failure
	if errors.As(err, &failure) {
		return failure
	}
	return &domain.Failure{Status: 400, Code: "CHUNK_INTERRUPTED", Detail: "chunk body was cut off"}
}

// write stores the chunk without moving the confirmed offset.
func (r *Receiver) write(groupID string, f domain.File, c Chunk) (Part, error) {
	var part Part
	var out io.Writer = io.Discard
	if f.Dest != domain.Skip {
		opened, err := r.staging.Append(groupID, f.ID, c.Offset)
		if err != nil {
			return nil, &diskError{err}
		}
		part, out = opened, opened
	}
	hash := sha256.New()
	disk := &writeRecorder{to: out}
	n, err := io.Copy(io.MultiWriter(disk, hash), io.LimitReader(c.Body, c.Length))
	switch {
	case disk.err != nil:
		return part, &diskError{disk.err}
	case err != nil:
		return part, err
	case n != c.Length:
		return part, io.ErrUnexpectedEOF
	case !strings.EqualFold(hex.EncodeToString(hash.Sum(nil)), c.SHA256):
		return part, &domain.Failure{Status: 422, Code: "CHUNK_CHECKSUM_MISMATCH", Detail: "chunk checksum mismatch"}
	}
	return part, nil
}
