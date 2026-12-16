package uk.hamdigital.tailnet

import uk.hamdigital.icom.IcomDatagram
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong

/** Each radio stream uses its own virtual UDP port, including during port negotiation. */
internal class TailnetSocket(private val peer: InetAddress, port: Int) : IcomDatagram {
    private val handle = AtomicLong(ArchTsNative.open(peer.hostAddress, port))
    init {
        if (handle.get() == 0L) throw IOException("无法绑定 Tailscale UDP 端口")
    }

    override fun localPort(): Int = (handle.get() and 0xffff).toInt()

    override fun send(packet: DatagramPacket) {
        if (packet.address != peer) throw IOException("电台地址已改变，请重新连接")
        if (ArchTsNative.send(handle.get(), packet.port, packet.data, packet.offset, packet.length) != packet.length)
            throw IOException("Tailscale UDP 发送失败")
    }

    override fun receive(packet: DatagramPacket) {
        val result = ArchTsNative.receive(handle.get(), packet.data, packet.offset, packet.length)
        if (result < 0L) throw IOException("Tailscale UDP 通道已关闭")
        packet.address = peer
        packet.port = (result ushr 16).toInt()
        packet.length = (result and 0xffff).toInt()
    }

    override fun close() {
        val id = handle.getAndSet(0)
        if (id != 0L) ArchTsNative.close(id)
    }
}
