package com.ashton.tagwriter

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import java.io.IOException

/** Writes one URI record to a tag, then reads it back to confirm. Runs off the main thread. */
object TagWriter {

    sealed class Outcome {
        object Success : Outcome()

        /** A blank tag was set up (NDEF formatted) and needs a second touch to be written and checked. */
        data class Formatted(val message: String) : Outcome()
        data class Failure(val message: String) : Outcome()
    }

    fun write(tag: Tag, url: String): Outcome {
        val record = NdefRecord.createUri(url)
        val message = NdefMessage(arrayOf(record))
        // createUri normalises the scheme, so compare against what will actually be stored.
        val expected = record.toUri().toString()
        val bytesNeeded = message.toByteArray().size

        Ndef.get(tag)?.let { ndef ->
            return try {
                ndef.connect()
                when {
                    !ndef.isWritable ->
                        Outcome.Failure("This tag is locked and can't be changed. Use a different tag.")
                    ndef.maxSize < bytesNeeded ->
                        Outcome.Failure("This tag is too small for that link (${ndef.maxSize} bytes, needs $bytesNeeded). Use an NTAG215 or larger.")
                    else -> {
                        ndef.writeNdefMessage(message)
                        verify(ndef.ndefMessage, expected)
                    }
                }
            } catch (e: TagLostException) {
                Outcome.Failure(MOVED)
            } catch (e: IOException) {
                Outcome.Failure(MOVED)
            } catch (e: FormatException) {
                Outcome.Failure("The tag returned unreadable data. Try again, or use a different tag.")
            } finally {
                runCatching { ndef.close() }
            }
        }

        NdefFormatable.get(tag)?.let { formatable ->
            return try {
                formatable.connect()
                formatable.format(message)
                // A Tag's tech list is fixed when it's discovered, so Ndef.get(tag) is always null
                // here and we can't read back yet. Next time the tag touches it shows up as Ndef,
                // so the normal path rewrites and verifies it. Don't log an unchecked tag.
                Outcome.Formatted("It was a blank tag, so it had to be set up first. Lift it away, then hold it to the phone again to finish.")
            } catch (e: TagLostException) {
                Outcome.Failure(MOVED)
            } catch (e: IOException) {
                Outcome.Failure(MOVED)
            } catch (e: FormatException) {
                Outcome.Failure("Couldn't format this tag. Use a different one.")
            } finally {
                runCatching { formatable.close() }
            }
        }

        return Outcome.Failure("This kind of tag isn't supported. Use NTAG213/215/216 stickers.")
    }

    private fun verify(readBack: NdefMessage?, url: String): Outcome {
        val written = readBack?.records?.firstOrNull()?.toUri()?.toString()
        return if (written == url) {
            Outcome.Success
        } else {
            Outcome.Failure("The tag didn't read back correctly. Hold it still and try again.")
        }
    }

    private const val MOVED = "The tag moved away before writing finished. Hold it still against the back of the phone and try again."
}
