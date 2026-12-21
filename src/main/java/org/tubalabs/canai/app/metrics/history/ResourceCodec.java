package org.tubalabs.canai.app.metrics.history;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.zip.CRC32C;

/** Big-endian v1 slot. Reject torn writes and uninitialized slots independently. */
final class ResourceCodec {
  static final int BYTES = 2 * Long.BYTES + 2 * Integer.BYTES
      + 7 * (Integer.BYTES + 2 * Double.BYTES);

  private ResourceCodec() {
  }

  static byte[] encode(ResourceDbo row) {
    final ByteBuffer bytes = ByteBuffer.allocate(BYTES);
    bytes.putLong(row.first()).putLong(row.last()).putInt(row.saturated());
    put(bytes, row.cores());
    put(bytes, row.cpuPercent());
    put(bytes, row.gb());
    put(bytes, row.ramPercent());
    put(bytes, row.running());
    put(bytes, row.occupied());
    put(bytes, row.waiting());
    bytes.putInt(checksum(bytes.array(), 0));
    return bytes.array();
  }

  static Optional<ResourceDbo> decode(byte[] data, int offset, long start, long end) {
    final ByteBuffer bytes = ByteBuffer.wrap(data, offset, BYTES);
    final long first = bytes.getLong();
    if (first < start || first >= end
        || bytes.getInt(offset + BYTES - Integer.BYTES) != checksum(data, offset)) {
      return Optional.empty();
    }
    return Optional.of(new ResourceDbo(first, bytes.getLong(), bytes.getInt(),
        get(bytes), get(bytes), get(bytes), get(bytes), get(bytes), get(bytes), get(bytes)));
  }

  private static void put(ByteBuffer bytes, CounterDbo counter) {
    bytes.putInt(counter.count()).putDouble(counter.sum()).putDouble(counter.peak());
  }

  private static CounterDbo get(ByteBuffer bytes) {
    return new CounterDbo(bytes.getInt(), bytes.getDouble(), bytes.getDouble());
  }

  private static int checksum(byte[] data, int offset) {
    final CRC32C crc = new CRC32C();
    crc.update(data, offset, BYTES - Integer.BYTES);
    return (int) crc.getValue();
  }
}
