package com.example.casting_receiver.network.pairing

import com.example.casting_receiver.network.protocol.ProtocolConstants
import java.net.URLEncoder


object PairingUri {
    const val SCHEME = "xcast"

    fun build(receiverId: String, receiverName: String, host: String?, port: Int, code: String): String {
        val params = buildList {
            add("v" to ProtocolConstants.PROTOCOL_VERSION.toString())
            add("id" to receiverId)
            add("name" to receiverName)
            if (!host.isNullOrBlank()) add("host" to host)
            add("port" to port.toString())
            add("code" to code)
        }
        return "$SCHEME://pair?" + params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
