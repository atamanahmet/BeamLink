package mdns

import "testing"

func TestIsAnnouncement(t *testing.T) {
	packet := func(flags byte, name string) []byte {
		return append([]byte{0, 0, flags, 0, 0, 0, 0, 1, 0, 0, 0, 0}, name...)
	}
	tests := []struct {
		name  string
		flags byte
		label string
		want  bool
	}{
		{"nexus response", 0x84, "\x09_beamlink\x04_tcp\x05local\x00", true},
		{"query", 0, "\x09_beamlink\x04_tcp\x05local\x00", false},
		{"other service", 0x84, "\x08_printer\x04_tcp", false},
	}
	for _, tt := range tests {
		if got := isAnnouncement(packet(tt.flags, tt.label)); got != tt.want {
			t.Errorf("%s: isAnnouncement = %v, want %v", tt.name, got, tt.want)
		}
	}
}
