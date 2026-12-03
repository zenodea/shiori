package shiori.android.sources

import okio.Buffer
import okio.buffer
import okio.gzip

/** Writes protobuf messages by hand, so that tests can also write what no library would. */
internal class Proto {
    val out = Buffer()
    fun varint(value: Long) {
        var rest = value
        while (rest and 0x7f.inv().toLong() != 0L) {
            out.writeByte((rest.toInt() and 0x7f) or 0x80)
            rest = rest ushr 7
        }
        out.writeByte(rest.toInt())
    }
    fun number(field: Int, value: Long) { varint(field.toLong() shl 3); varint(value) }
    fun bytes(field: Int, value: ByteArray) { varint((field.toLong() shl 3) or 2); varint(value.size.toLong()); out.write(value) }
    fun text(field: Int, value: String) = bytes(field, value.encodeToByteArray())
    fun message(field: Int, build: Proto.() -> Unit) = bytes(field, proto(build))
}

internal fun proto(build: Proto.() -> Unit): ByteArray = Proto().apply(build).out.readByteArray()

internal fun gzipped(write: (okio.BufferedSink) -> Unit): ByteArray =
    Buffer().also { out -> (out as okio.Sink).gzip().buffer().use(write) }.readByteArray()
