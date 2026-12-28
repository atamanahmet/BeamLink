package disk

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

const groupID = "00000000-0000-0000-0000-000000000099"

func staged(t *testing.T) (Staging, domain.Group) {
	card := t.TempDir()
	s := Staging{Music: filepath.Join(card, "Music"), Animations: filepath.Join(card, "Animations")}
	group := domain.Group{ID: groupID, Files: []domain.File{
		{ID: "a", Path: "Album/01.flac", Size: 3, Dest: domain.Music},
		{ID: "b", Path: "Album/02.flac", Size: 3, Dest: domain.Music},
	}}
	if err := s.Create(group); err != nil {
		t.Fatal(err)
	}
	for _, f := range group.Files {
		part, err := s.Append(group.ID, f.ID, 0)
		if err != nil {
			t.Fatal(err)
		}
		if _, err := part.Write([]byte("new")); err != nil {
			t.Fatal(err)
		}
		if err := part.Keep(); err != nil {
			t.Fatal(err)
		}
		if err := s.Finish(group.ID, f.ID); err != nil {
			t.Fatal(err)
		}
	}
	return s, group
}

func content(t *testing.T, path ...string) string {
	t.Helper()
	data, err := os.ReadFile(filepath.Join(path...))
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func TestPublish_DoesNotOverwrite(t *testing.T) {
	s, group := staged(t)
	album := filepath.Join(s.Music, "Album")
	if err := os.MkdirAll(album, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(album, "01.flac"), []byte("old"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := s.Publish(group); err != nil {
		t.Fatal(err)
	}
	if got := content(t, album, "01.flac"); got != "old" {
		t.Errorf("01.flac = %q, want old", got)
	}
	if got := content(t, album, "01 (2).flac"); got != "new" {
		t.Errorf("01 (2).flac = %q, want new", got)
	}
}

func TestPublish_ContinuesAfterAPowerCut(t *testing.T) {
	s, group := staged(t)
	album := filepath.Join(s.Music, "Album")
	if err := os.MkdirAll(album, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(s.path(group.ID, "publishing"), nil, 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.Rename(s.path(group.ID, "a.done"), filepath.Join(album, "01.flac")); err != nil {
		t.Fatal(err)
	}

	left, err := s.Load()
	if err != nil || len(left) != 1 || !left[0].Publishing {
		t.Fatalf("Load() = %+v %v, want one publishing transfer", left, err)
	}
	if err := s.Publish(left[0].Group); err != nil {
		t.Fatal(err)
	}
	entries, err := os.ReadDir(album)
	if err != nil || len(entries) != 2 {
		t.Fatalf("album has %d files, %v, want 2", len(entries), err)
	}
	if left, err := s.Load(); err != nil || len(left) != 0 {
		t.Errorf("Load() after publish = %v %v", left, err)
	}
}

func TestLoad_RemovesATransferWithoutARecord(t *testing.T) {
	s, group := staged(t)
	if err := os.WriteFile(s.path(group.ID, "record.json"), []byte("{broken"), 0o600); err != nil {
		t.Fatal(err)
	}
	left, err := s.Load()
	if err != nil || len(left) != 0 {
		t.Fatalf("Load() = %v %v, want nothing", left, err)
	}
	if _, err := os.Stat(filepath.Join(s.root(), group.ID)); !os.IsNotExist(err) {
		t.Errorf("folder still there: %v", err)
	}
}
