package com.beamlink.peer.event

import com.beamlink.peer.net.NexusClient
import com.beamlink.peer.receive.IncomingOffer
import com.getcapacitor.JSObject

/**
 * Turns native values into web view objects.
 */
object PluginJson {

    fun progress(slot: ProgressBus.Slot): JSObject {
        val item = JSObject()
        item.put("bytes", slot.bytes)
        item.put("total", slot.total)
        item.put("state", slot.state)
        item.put("direction", slot.direction)
        if (slot.error != null) {
            item.put("error", slot.error)
        }
        if (slot.name != null) {
            item.put("name", slot.name)
        }
        if (slot.peer != null) {
            item.put("peer", slot.peer)
        }
        return item
    }

    fun peer(peer: NexusClient.PeerSummary): JSObject {
        val item = JSObject()
        item.put("id", peer.id)
        item.put("deviceName", peer.deviceName)
        item.put("ipAddress", peer.ipAddress)
        item.put("online", peer.online)
        if (peer.tlsPort != null) {
            item.put("tlsPort", peer.tlsPort)
        }
        if (peer.tlsFingerprint != null) {
            item.put("tlsFingerprint", peer.tlsFingerprint)
        }
        return item
    }

    fun incoming(offer: IncomingOffer): JSObject {
        return JSObject()
            .put("id", offer.id.toString())
            .put("type", offer.type)
            .put("name", offer.name)
            .put("fileCount", offer.transferIds.size)
            .put("totalSize", offer.totalSize)
            .put("sourceDeviceId", offer.sourceDeviceId)
    }
}
