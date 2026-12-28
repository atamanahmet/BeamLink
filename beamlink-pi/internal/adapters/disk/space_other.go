//go:build !linux

package disk

import "math"

// freeSpace has no check on development machines.
func freeSpace(string) (int64, error) {
	return math.MaxInt64, nil
}
