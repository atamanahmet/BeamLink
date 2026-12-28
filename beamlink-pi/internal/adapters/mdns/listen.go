// Package mdns listens for the Nexus announcing itself.
package mdns

import (
	"bytes"
	"context"
	"net"
)

// Listen calls wake for each Nexus announcement until the context ends. It sends nothing.
func Listen(ctx context.Context, wake func()) error {
	conn, err := net.ListenMulticastUDP("udp4", nil, &net.UDPAddr{IP: net.IPv4(224, 0, 0, 251), Port: 5353})
	if err != nil {
		return err
	}
	stop := context.AfterFunc(ctx, func() { conn.Close() })
	defer stop()
	packet := make([]byte, 9000)
	for {
		size, _, err := conn.ReadFromUDP(packet)
		if ctx.Err() != nil {
			return nil
		}
		if err != nil {
			return err
		}
		if isAnnouncement(packet[:size]) {
			wake()
		}
	}
}

// isAnnouncement is true for a DNS response that names the BeamLink service.
func isAnnouncement(packet []byte) bool {
	return len(packet) > 12 && packet[2]&0x80 != 0 && bytes.Contains(packet, []byte("\x09_beamlink\x04_tcp"))
}
