package disk

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

var _ app.Staging = Staging{}

// Staging keeps unfinished transfers in a hidden folder of the music folder.
//
// Each transfer has a folder with record.json, written once, one <id>.part file
// per file, renamed to <id>.done when complete. The part files are the progress.
type Staging struct {
	Music      string
	Animations string
}

func (s Staging) root() string {
	return filepath.Join(s.Music, ".beamlink-partial")
}

func (s Staging) path(groupID, name string) string {
	return filepath.Join(s.root(), groupID, name)
}

// Create stores the record of a new transfer.
func (s Staging) Create(group domain.Group) error {
	data, err := json.Marshal(group)
	if err != nil {
		return err
	}
	return writeFile(s.path(group.ID, "record.json"), data)
}

// Load reads the transfers left on disk and removes the unreadable ones.
func (s Staging) Load() ([]app.Staged, error) {
	entries, err := os.ReadDir(s.root())
	if errors.Is(err, os.ErrNotExist) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	var out []app.Staged
	for _, entry := range entries {
		var group domain.Group
		data, err := os.ReadFile(s.path(entry.Name(), "record.json"))
		if err != nil || json.Unmarshal(data, &group) != nil || group.ID != entry.Name() {
			if err := s.Remove(entry.Name()); err != nil {
				return nil, err
			}
			continue
		}
		staged := app.Staged{Group: group, Done: map[string]bool{}, Length: map[string]int64{}}
		_, err = os.Stat(s.path(group.ID, "publishing"))
		staged.Publishing = err == nil
		for _, f := range group.Files {
			if _, err := os.Stat(s.path(group.ID, f.ID+".done")); err == nil {
				staged.Done[f.ID] = true
			} else if info, err := os.Stat(s.path(group.ID, f.ID+".part")); err == nil {
				staged.Length[f.ID] = info.Size()
			}
		}
		out = append(out, staged)
	}
	return out, nil
}

type part struct {
	file  *os.File
	start int64
	end   int64
}

// Append opens a part file, cut to the confirmed offset.
func (s Staging) Append(groupID, fileID string, offset int64) (app.Part, error) {
	file, err := os.OpenFile(s.path(groupID, fileID+".part"), os.O_WRONLY|os.O_CREATE, 0o600)
	if err != nil {
		return nil, err
	}
	err = file.Truncate(offset)
	if err == nil {
		_, err = file.Seek(offset, 0)
	}
	if err != nil {
		return nil, errors.Join(err, file.Close())
	}
	return &part{file: file, start: offset, end: offset}, nil
}

func (p *part) Write(data []byte) (int, error) {
	n, err := p.file.Write(data)
	p.end += int64(n)
	return n, err
}

// Keep syncs each time another block of bytes is complete.
func (p *part) Keep() error {
	var err error
	if p.start/domain.SyncEvery != p.end/domain.SyncEvery {
		err = p.file.Sync()
	}
	return errors.Join(err, p.file.Close())
}

func (p *part) Drop() error {
	return errors.Join(p.file.Truncate(p.start), p.file.Close())
}

// Finish syncs a complete file and marks it done. An absent part is an empty or
// skipped file and gets an empty marker.
func (s Staging) Finish(groupID, fileID string) error {
	file, err := os.OpenFile(s.path(groupID, fileID+".part"), os.O_WRONLY|os.O_CREATE, 0o600)
	if err != nil {
		return err
	}
	if err := errors.Join(file.Sync(), file.Close()); err != nil {
		return err
	}
	return os.Rename(file.Name(), s.path(groupID, fileID+".done"))
}

// Publish moves the files into place. It can be repeated after a power cut.
func (s Staging) Publish(group domain.Group) error {
	if err := writeFile(s.path(group.ID, "publishing"), nil); err != nil {
		return err
	}
	for _, f := range group.Files {
		var root string
		switch f.Dest {
		case domain.Music:
			root = s.Music
		case domain.Animations:
			root = s.Animations
		case domain.Skip:
			continue
		default:
			return fmt.Errorf("unknown destination %v", f.Dest)
		}
		done := s.path(group.ID, f.ID+".done")
		if _, err := os.Stat(done); errors.Is(err, os.ErrNotExist) {
			continue
		}
		target := filepath.Join(root, filepath.FromSlash(f.Path))
		if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
			return err
		}
		if err := os.Chmod(done, 0o644); err != nil {
			return err
		}
		if err := os.Rename(done, firstFree(target)); err != nil {
			return err
		}
	}
	return s.Remove(group.ID)
}

// firstFree adds a number to a taken name.
func firstFree(wanted string) string {
	extension := filepath.Ext(wanted)
	stem := strings.TrimSuffix(wanted, extension)
	candidate := wanted
	for number := 2; ; number++ {
		if _, err := os.Lstat(candidate); errors.Is(err, os.ErrNotExist) {
			return candidate
		}
		candidate = stem + " (" + strconv.Itoa(number) + ")" + extension
	}
}

// Remove deletes a transfer folder.
func (s Staging) Remove(groupID string) error {
	return os.RemoveAll(filepath.Join(s.root(), groupID))
}

// Free is the space left on the card of the music folder.
func (s Staging) Free() (int64, error) {
	if err := os.MkdirAll(s.root(), 0o700); err != nil {
		return 0, err
	}
	return freeSpace(s.root())
}
