package domain

import (
	"strings"
	"unicode/utf8"
)

// ValidID is true for a UUID. Ids are used as file names, so nothing else passes.
func ValidID(id string) bool {
	if len(id) != 36 {
		return false
	}
	for i, c := range id {
		dash := i == 8 || i == 13 || i == 18 || i == 23
		if dash != (c == '-') || !dash && !strings.ContainsRune("0123456789abcdefABCDEF", c) {
			return false
		}
	}
	return true
}

// ValidName is true for a single safe path segment.
func ValidName(name string) bool {
	if strings.TrimSpace(name) == "" || name == "." || name == ".." || len(name) > 255 || !utf8.ValidString(name) {
		return false
	}
	if strings.HasSuffix(name, ".") || strings.HasSuffix(name, " ") {
		return false
	}
	for _, c := range name {
		if c <= 0x1F || c == 0x7F || c == '/' || c == '\\' || c == ':' {
			return false
		}
	}
	return true
}

// ValidPath is true for safe segments joined by slashes.
func ValidPath(path string) bool {
	if len(path) > 1024 {
		return false
	}
	for segment := range strings.SplitSeq(path, "/") {
		if !ValidName(segment) {
			return false
		}
	}
	return true
}
