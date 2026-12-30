package jp.mikan3nd.yohaku

import android.content.ContentResolver
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File

/**
 * Reads a small, display-oriented summary from image EXIF and copies only explicitly
 * approved capture metadata to a processed JPEG.
 *
 * Privacy: copied exports never inherit arbitrary source metadata. The default export
 * omits GPS/location data, serial numbers, device identifiers, maker notes, XMP, and
 * all tags outside [CAPTURE_TAGS]. GPS fields are copied only when [includeGps] is true.
 * The destination is expected to be a clean JPEG produced by the image-processing step.
 */
data class ExifSummary(
    val camera: String?,
    val capturedAt: String?,
    val exposureTime: String?,
    val iso: String?,
    val aperture: String?,
    val focalLength: String?,
    val gpsPresent: Boolean,
)

object ExifMetadata {
    private val CAPTURE_TAGS = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_APERTURE_VALUE,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_LENS_MODEL,
    )

    // This explicit set is the only location metadata this helper can export or clear.
    private val GPS_TAGS = listOf(
        ExifInterface.TAG_GPS_VERSION_ID,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_BEARING,
        ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_DISTANCE,
        ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_DIFFERENTIAL,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
    )

    /** Reads common capture details. Corrupt, unsupported, inaccessible, or non-EXIF input returns an empty summary. */
    fun read(uri: Uri, resolver: ContentResolver): ExifSummary {
        val exif = readExif(uri, resolver)
            ?: return ExifSummary(null, null, null, null, null, null, false)

        val make = exif.attribute(ExifInterface.TAG_MAKE)
        val model = exif.attribute(ExifInterface.TAG_MODEL)
        val camera = listOfNotNull(make, model)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .takeIf { it.isNotEmpty() }

        val gpsPresent = GPS_TAGS.any { exif.attribute(it) != null }
        return ExifSummary(
            camera = camera,
            capturedAt = exif.attribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.attribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?: exif.attribute(ExifInterface.TAG_DATETIME),
            exposureTime = exif.attribute(ExifInterface.TAG_EXPOSURE_TIME),
            iso = exif.attribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                ?: exif.attribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY),
            aperture = exif.attribute(ExifInterface.TAG_F_NUMBER)
                ?: exif.attribute(ExifInterface.TAG_APERTURE_VALUE),
            focalLength = exif.attribute(ExifInterface.TAG_FOCAL_LENGTH),
            gpsPresent = gpsPresent,
        )
    }

    /**
     * Copies the explicit capture-tag allowlist from [sourceUri] to [target]. The target
     * must already be a clean JPEG created by processing. If [includeGps] is false,
     * known GPS fields on that target are removed as an additional safeguard.
     * Any read/write failure returns false; true indicates that the allowlisted metadata
     * was successfully written (or that no transferable fields were present).
     */
    fun copySafeMetadata(
        sourceUri: Uri,
        resolver: ContentResolver,
        target: File,
        includeGps: Boolean,
    ): Boolean {
        val source = readExif(sourceUri, resolver) ?: return false
        return try {
            val destination = ExifInterface(target.absolutePath)
            var hasChanges = false

            for (tag in CAPTURE_TAGS) {
                source.attribute(tag)?.let { value ->
                    destination.setAttribute(tag, value)
                    hasChanges = true
                }
            }

            if (includeGps) {
                for (tag in GPS_TAGS) {
                    source.attribute(tag)?.let { value ->
                        destination.setAttribute(tag, value)
                        hasChanges = true
                    }
                }
            } else {
                for (tag in GPS_TAGS) {
                    if (destination.attribute(tag) != null) {
                        destination.setAttribute(tag, null)
                        hasChanges = true
                    }
                }
            }

            if (hasChanges) destination.saveAttributes()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun readExif(uri: Uri, resolver: ContentResolver): ExifInterface? = try {
        resolver.openInputStream(uri)?.use { input -> ExifInterface(input) }
    } catch (_: Exception) {
        null
    }

    private fun ExifInterface.attribute(tag: String): String? = try {
        getAttribute(tag)?.takeIf(String::isNotBlank)
    } catch (_: Exception) {
        null
    }
}
