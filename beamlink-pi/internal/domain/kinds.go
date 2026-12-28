package domain

import (
	"path"
	"slices"
	"strings"
)

// Destination is where a received file ends up. The zero value is unset.
type Destination int

const (
	// Music is the music folder.
	Music Destination = iota + 1
	// Animations is the animation folder.
	Animations
	// Skip means the bytes are checked and thrown away.
	Skip
)

func (d Destination) String() string {
	switch d {
	case Music:
		return "music"
	case Animations:
		return "animations"
	case Skip:
		return "skip"
	default:
		return "unset"
	}
}

type kind int

const (
	other kind = iota
	audio
	animation
	companion
	picture
)

func kindOf(name string) kind {
	if strings.HasPrefix(path.Base(name), ".") {
		return other
	}
	switch strings.ToLower(path.Ext(name)) {
	case ".flac", ".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".aif", ".aiff":
		return audio
	case ".gif", ".json", ".lottie", ".apng", ".mp4", ".webm":
		return animation
	case ".jpg", ".jpeg", ".png", ".webp":
		return picture
	case ".cue", ".lrc", ".m3u", ".m3u8", ".log", ".txt", ".nfo", ".pdf":
		return companion
	default:
		return other
	}
}

// Filter widens what the deck accepts. The zero value takes music and animations only.
type Filter struct {
	// Any accepts every file type.
	Any bool
	// Extra lists more accepted extensions, lower case with the dot.
	Extra []string
}

// NewFilter reads a comma separated list such as "zip,.iso".
func NewFilter(extensions string, any bool) Filter {
	filter := Filter{Any: any}
	for item := range strings.SplitSeq(extensions, ",") {
		if item = strings.ToLower(strings.TrimPrefix(strings.TrimSpace(item), ".")); item != "" {
			filter.Extra = append(filter.Extra, "."+item)
		}
	}
	return filter
}

// allows is true when the user opened the filter for this file. Hidden files stay out.
func (f Filter) allows(name string) bool {
	if strings.HasPrefix(path.Base(name), ".") {
		return false
	}
	return f.Any || slices.Contains(f.Extra, strings.ToLower(path.Ext(name)))
}

// Destinations places each file of one request. It is false when nothing is wanted.
//
// A folder with music is an album and keeps its pictures and notes. A folder
// without music but with an animation is an animation and keeps its pictures.
// Loose files are placed one by one, and pictures and notes follow loose music.
// Files the filter allows go to the music folder, or stay with their animation.
func (f Filter) Destinations(names []string, folder bool) ([]Destination, bool) {
	var hasAudio, hasAnimation, hasAllowed bool
	for _, name := range names {
		switch kindOf(name) {
		case audio:
			hasAudio = true
		case animation:
			hasAnimation = true
		default:
			hasAllowed = hasAllowed || f.allows(name)
		}
	}
	if !hasAudio && !hasAnimation && !hasAllowed {
		return nil, false
	}
	out := make([]Destination, len(names))
	for i, name := range names {
		k, allowed := kindOf(name), f.allows(name)
		switch {
		case k == other && !allowed:
			out[i] = Skip
		case folder && hasAudio:
			out[i] = Music
		case folder && hasAnimation:
			if k == animation || k == picture || allowed {
				out[i] = Animations
			} else {
				out[i] = Skip
			}
		case k == animation:
			out[i] = Animations
		case k == audio || allowed || hasAudio:
			out[i] = Music
		default:
			out[i] = Skip
		}
	}
	return out, true
}
