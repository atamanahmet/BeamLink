package server

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net/http"
	"path"
	"strconv"
	"strings"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

const (
	bodyTimeout = time.Minute
	maxFiles    = 2000
)

// Senders looks up listed devices.
type Senders interface {
	Sender(ctx context.Context, deviceID string) (domain.Sender, bool, error)
}

// Server handles the peer routes.
type Server struct {
	Receiver *app.Receiver
	Account  *app.Account
	Senders  Senders
	Filter   domain.Filter
}

type registration struct {
	TransferID          string `json:"transferId"`
	BatchTransferID     string `json:"batchTransferId"`
	DirectoryTransferID string `json:"directoryTransferId"`
	SourceDeviceID      string `json:"sourceDeviceId"`
	DirectoryName       string `json:"directoryName"`
	FileName            string `json:"fileName"`
	FileSize            *int64 `json:"fileSize"`
	Files               []struct {
		TransferID   string `json:"transferId"`
		FileName     string `json:"fileName"`
		RelativePath string `json:"relativePath"`
		FileSize     *int64 `json:"fileSize"`
	} `json:"files"`
}

type handler func(w http.ResponseWriter, r *http.Request, senderID string) (any, error)

// Handler serves the transfer routes.
func (s *Server) Handler() http.Handler {
	mux := http.NewServeMux()
	routes := map[string]handler{
		"POST /api/transfers/receive":              s.register(single),
		"POST /api/transfers/receive-batch":        s.register(batch),
		"POST /api/transfers/receive-directory":    s.register(directory),
		"PATCH /api/transfers/{id}/chunk":          s.chunk,
		"GET /api/transfers/{id}/offset":           s.offset,
		"DELETE /api/transfers/{id}/cancel-notify": s.abort("CANCELLED", false),
		"POST /api/transfers/{id}/expire-notify":   s.abort("EXPIRED", false),
		"POST /api/transfers/{id}/fail-notify":     s.abort("SENDER_FAILED", false),
		"POST /api/transfers/{id}/pause-notify":    s.abort("PAUSED", true),
		"POST /api/transfers/{id}/resume-notify":   func(http.ResponseWriter, *http.Request, string) (any, error) { return nil, nil },
	}
	for pattern, next := range routes {
		mux.Handle(pattern, s.guard(next))
	}
	return mux
}

// guard lets only a local caller with a valid peer token through.
func (s *Server) guard(next handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !localAddress(r) {
			writeError(w, &domain.Failure{Status: 403, Code: "FORBIDDEN", Detail: "access denied"})
			return
		}
		tokens := s.Account.State().Tokens
		sender, err := verifyToken(r.Header.Get("X-Public-Token"), r.Header.Get("X-Public-Id"), tokens.NexusPublicKey, time.Now())
		if err != nil {
			writeError(w, &domain.Failure{Status: 401, Code: "UNAUTHORIZED", Detail: "invalid peer token"})
			return
		}
		if err := http.NewResponseController(w).SetReadDeadline(time.Now().Add(bodyTimeout)); err != nil {
			log.Printf("read deadline: %v", err)
		}
		reply, err := next(w, r, sender)
		if err != nil {
			writeError(w, err)
			return
		}
		if reply == nil {
			return
		}
		w.Header().Set("Content-Type", "application/json")
		if err := json.NewEncoder(w).Encode(reply); err != nil {
			log.Printf("reply: %v", err)
		}
	})
}

func writeError(w http.ResponseWriter, err error) {
	var failure *domain.Failure
	if !errors.As(err, &failure) {
		log.Printf("request: %v", err)
		failure = &domain.Failure{Status: 500, Code: "INTERNAL_ERROR", Detail: "unexpected error"}
	}
	body := map[string]any{
		"type":   "about:blank",
		"title":  http.StatusText(failure.Status),
		"status": failure.Status,
		"detail": failure.Detail,
		"code":   failure.Code,
	}
	if failure.Expected != nil {
		body["expectedOffset"] = *failure.Expected
	}
	w.Header().Set("Content-Type", "application/problem+json")
	w.WriteHeader(failure.Status)
	if err := json.NewEncoder(w).Encode(body); err != nil {
		log.Printf("reply: %v", err)
	}
}

func invalid(code, detail string) error {
	return &domain.Failure{Status: 400, Code: code, Detail: detail}
}

type entry struct {
	id   string
	path string
	size *int64
}

type request struct {
	groupID string
	folder  string
	files   []entry
}

func single(in registration) (request, error) {
	return request{groupID: in.TransferID, files: []entry{{in.TransferID, in.FileName, in.FileSize}}}, nil
}

func batch(in registration) (request, error) {
	out := request{groupID: in.BatchTransferID}
	for _, f := range in.Files {
		out.files = append(out.files, entry{f.TransferID, f.FileName, f.FileSize})
	}
	return out, nil
}

func directory(in registration) (request, error) {
	out := request{groupID: in.DirectoryTransferID, folder: in.DirectoryName}
	if !domain.ValidName(out.folder) || strings.HasPrefix(out.folder, ".") {
		return out, invalid("INVALID_PATH", "invalid path")
	}
	for _, f := range in.Files {
		out.files = append(out.files, entry{f.TransferID, f.RelativePath, f.FileSize})
	}
	return out, nil
}

// plan validates a request and places its files.
func plan(in request, sender domain.Sender, filter domain.Filter) (domain.Group, error) {
	group := domain.Group{ID: in.groupID, Sender: sender}
	if !domain.ValidID(in.groupID) || len(in.files) == 0 || len(in.files) > maxFiles {
		return group, invalid("INVALID_REQUEST", "bad transfer id or file count")
	}
	names := make([]string, len(in.files))
	for i, f := range in.files {
		if !domain.ValidID(f.id) || !domain.ValidPath(f.path) || in.folder == "" && strings.Contains(f.path, "/") {
			return group, invalid("INVALID_PATH", "invalid path")
		}
		if f.size == nil || *f.size < 0 || *f.size > 1<<40 {
			return group, invalid("INVALID_FILE_SIZE", "invalid file size")
		}
		names[i] = f.path
	}
	destinations, wanted := filter.Destinations(names, in.folder != "")
	if !wanted {
		return group, &domain.Failure{Status: 415, Code: "FILE_TYPE_NOT_ALLOWED", Detail: "file types not accepted, " + strconv.Itoa(len(names)) + " file(s)"}
	}
	for i, f := range in.files {
		group.Files = append(group.Files, domain.File{ID: f.id, Path: path.Join(in.folder, f.path), Size: *f.size, Dest: destinations[i]})
	}
	return group, nil
}

func (s *Server) register(read func(registration) (request, error)) handler {
	return func(w http.ResponseWriter, r *http.Request, senderID string) (any, error) {
		var in registration
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<20)).Decode(&in); err != nil {
			return nil, invalid("INVALID_REQUEST", "malformed request body")
		}
		if in.SourceDeviceID != senderID {
			return nil, &domain.Failure{Status: 403, Code: "FORBIDDEN", Detail: "access denied"}
		}
		sender, listed, err := s.Senders.Sender(r.Context(), senderID)
		if err != nil {
			log.Printf("peer list: %v", err)
		}
		if !listed {
			return nil, &domain.Failure{Status: 403, Code: "SENDER_NOT_LISTED", Detail: "this device is not in the device list"}
		}
		out, err := read(in)
		if err != nil {
			return nil, err
		}
		group, err := plan(out, sender, s.Filter)
		if err != nil {
			log.Printf("refused: %v", err)
			return nil, err
		}
		return nil, s.Receiver.Register(group)
	}
}

func (s *Server) chunk(_ http.ResponseWriter, r *http.Request, senderID string) (any, error) {
	var start, end, total int64
	if _, err := fmt.Sscanf(r.Header.Get("Content-Range"), "bytes %d-%d/%d", &start, &end, &total); err != nil {
		return nil, invalid("INVALID_CHUNK_LENGTH", "bad Content-Range")
	}
	return s.Receiver.Chunk(app.Chunk{
		FileID:   r.PathValue("id"),
		SenderID: senderID,
		Offset:   start,
		Length:   end - start + 1,
		SHA256:   r.Header.Get("X-Chunk-SHA256"),
		Body:     r.Body,
	})
}

func (s *Server) offset(_ http.ResponseWriter, r *http.Request, senderID string) (any, error) {
	offset, err := s.Receiver.Offset(r.PathValue("id"), senderID)
	if err != nil {
		return nil, err
	}
	return map[string]int64{"confirmedOffset": offset}, nil
}

func (s *Server) abort(reason string, senderStillOpen bool) handler {
	return func(_ http.ResponseWriter, r *http.Request, senderID string) (any, error) {
		return nil, s.Receiver.Abort(r.PathValue("id"), senderID, reason, senderStillOpen)
	}
}
