package domain

import (
	"encoding/base64"
	"fmt"
	"reflect"
	"strings"
	"testing"
	"time"
)

func TestDestinations(t *testing.T) {
	tests := []struct {
		name   string
		files  []string
		folder bool
		want   []Destination
	}{
		{"album keeps art and notes", []string{"01.flac", "cover.jpg", "art.gif", "rip.log", "x.exe", ".DS_Store"}, true,
			[]Destination{Music, Music, Music, Music, Skip, Skip}},
		{"animation folder keeps frames", []string{"a.json", "img/1.png", "notes.txt"}, true,
			[]Destination{Animations, Animations, Skip}},
		{"loose files split", []string{"a.mp3", "b.gif"}, false, []Destination{Music, Animations}},
		{"lone text", []string{"a.txt"}, false, nil},
		{"lone photo", []string{"a.jpg"}, false, nil},
	}
	for _, tt := range tests {
		got, ok := Filter{}.Destinations(tt.files, tt.folder)
		if ok != (tt.want != nil) || !reflect.DeepEqual(got, tt.want) {
			t.Errorf("%s: Destinations(%v) = %v %v, want %v", tt.name, tt.files, got, ok, tt.want)
		}
	}
}

func TestFilter_WidensWhatIsAccepted(t *testing.T) {
	files := []string{"a.zip", "b.iso", ".hidden"}
	tests := []struct {
		name   string
		filter Filter
		want   []Destination
	}{
		{"default", Filter{}, nil},
		{"one extra", NewFilter(" ZIP ,", false), []Destination{Music, Skip, Skip}},
		{"any", NewFilter("", true), []Destination{Music, Music, Skip}},
	}
	for _, tt := range tests {
		got, ok := tt.filter.Destinations(files, false)
		if ok != (tt.want != nil) || !reflect.DeepEqual(got, tt.want) {
			t.Errorf("%s: Destinations(%v) = %v %v, want %v", tt.name, files, got, ok, tt.want)
		}
	}
}

func TestValidPath_RefusesEscapes(t *testing.T) {
	for _, path := range []string{"", "..", "a/../b", "/a", "a//b", `a\b`, "c:x", "a/.."} {
		if ValidPath(path) {
			t.Errorf("ValidPath(%q) = true, want false", path)
		}
	}
	if !ValidPath("Album (1999)/CD 1/01 - song.flac") {
		t.Error("ValidPath refused a normal path")
	}
	if ValidID("../../../../../../../../etc/passwd000") {
		t.Error("ValidID accepted a path")
	}
}

func TestJudge(t *testing.T) {
	start := time.Unix(1000, 0)
	tests := []struct {
		after      time.Duration
		recovering bool
		want       Verdict
	}{
		{59 * time.Second, false, Wait},
		{time.Minute, false, Fail},
		{time.Minute, true, Ask},
		{10 * time.Minute, true, Fail},
	}
	for _, tt := range tests {
		if got := Judge(start.Add(tt.after), start, start, tt.recovering); got != tt.want {
			t.Errorf("Judge(after %v, recovering %v) = %v, want %v", tt.after, tt.recovering, got, tt.want)
		}
	}
}

func TestRetryPlan_GoesQuietThenHourly(t *testing.T) {
	var plan RetryPlan
	for _, want := range append(quickDelays(), SilentRetry, SilentRetry) {
		if got := plan.Next(); got != want {
			t.Fatalf("Next() = %v, want %v", got, want)
		}
	}
	plan.Reset()
	if got := plan.Next(); got != 5*time.Second {
		t.Errorf("Next() after reset = %v, want 5s", got)
	}
}

func TestNextPoll_StopsWhenRejected(t *testing.T) {
	if _, retry := NextPoll(&EnrollError{403, "access_denied"}, time.Second, false); retry {
		t.Error("retried a rejected device")
	}
	if _, retry := NextPoll(&EnrollError{401, "invalid_grant"}, time.Second, true); retry {
		t.Error("retried invalid_grant twice")
	}
	if wait, _ := NextPoll(&EnrollError{429, "slow_down"}, 58*time.Second, false); wait != maxSlowDown {
		t.Errorf("slow down wait = %v, want %v", wait, maxSlowDown)
	}
}

func TestCanonicalPin(t *testing.T) {
	got, err := CanonicalPin(strings.TrimSuffix(strings.Repeat("AB:", 32), ":"))
	if err != nil || got != strings.Repeat("ab", 32) {
		t.Errorf("CanonicalPin = %q %v", got, err)
	}
	if _, err := CanonicalPin("abcd"); err == nil {
		t.Error("short pin accepted")
	}
}

func TestRefreshAt_FollowsTheEarlierExpiry(t *testing.T) {
	token := func(exp int64) string {
		return "h." + base64.RawURLEncoding.EncodeToString(fmt.Appendf(nil, `{"exp":%d}`, exp)) + ".s"
	}
	early, late := time.Unix(2_000_000_000, 0), time.Unix(2_100_000_000, 0)
	got := RefreshAt(Tokens{AuthToken: token(late.Unix()), PublicToken: token(early.Unix())})
	if !got.Equal(early.Add(-RefreshMargin)) {
		t.Errorf("RefreshAt = %v", got)
	}
}
