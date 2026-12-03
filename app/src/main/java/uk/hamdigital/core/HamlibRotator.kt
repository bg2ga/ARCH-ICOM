package uk.hamdigital.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

/** Minimal Hamlib rotctld client. The radio-side bridge can be network or Bluetooth-to-serial. */
object HamlibRotator {
    suspend fun point(host: String, port: Int, azimuth: Double, elevation: Double): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.trim(), port), 4_000)
                    socket.soTimeout = 4_000
                    BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII)).use { out ->
                        out.write("P %.1f %.1f\n".format(azimuth.coerceIn(0.0, 360.0), elevation.coerceIn(0.0, 180.0)))
                        out.flush()
                        socket.getInputStream().read(ByteArray(256))
                        Unit
                    }
                }
            }
        }

    suspend fun stop(host: String, port: Int): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host.trim(), port), 4_000)
                BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII)).use { out ->
                    out.write("S\n")
                    out.flush()
                }
            }
        }
    }
}
