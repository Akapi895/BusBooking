package com.example.busbooking.notification.internal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;

/** Binary form of a job's recipient and data, encrypted as a whole before it is stored. */
final class PayloadCodec {
    private static final int VERSION = 1;

    private PayloadCodec() { }

    record Payload(String recipient, Map<String, String> data) {
        @Override public String toString() { return "Payload[REDACTED]"; }
    }

    static byte[] encode(String recipient, Map<String, String> data) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeUTF(recipient);
            out.writeShort(data.size());
            for (var entry : data.entrySet()) {
                out.writeUTF(entry.getKey());
                out.writeUTF(entry.getValue());
            }
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return bytes.toByteArray();
    }

    static Payload decode(byte[] encoded) {
        try (var in = new DataInputStream(new ByteArrayInputStream(encoded))) {
            if (in.readByte() != VERSION) throw new IllegalStateException("Unsupported notification payload");
            String recipient = in.readUTF();
            int size = in.readShort();
            var data = new HashMap<String, String>(size);
            for (int i = 0; i < size; i++) data.put(in.readUTF(), in.readUTF());
            return new Payload(recipient, data);
        } catch (IOException malformed) {
            throw new IllegalStateException("Malformed notification payload", malformed);
        }
    }
}
