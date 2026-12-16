package uk.hamdigital.icom;

import java.io.IOException;
import java.net.DatagramPacket;

/** One bound bidirectional UDP endpoint, owned by exactly one radio stream. */
public interface IcomDatagram extends AutoCloseable {
    /** Port on the transport network, advertised in the radio's connection request. */
    int localPort();
    void send(DatagramPacket packet) throws IOException;
    /** Fill one packet, including the sender's address, port and actual payload length. */
    void receive(DatagramPacket packet) throws IOException;
    /** Must unblock a concurrent receive without waiting for the receive thread to exit. */
    @Override void close();

    interface Factory {
        /** A nonpositive preferred port requests an ephemeral port. Never fall back to another network. */
        IcomDatagram open(int preferredLocalPort) throws IOException;
    }
}
