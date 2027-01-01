package jp.mikan3nd.yohaku

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Available watermark treatments for a photo recipe. */
enum class WatermarkStyle { NONE, CLASSIC, TECH, MINIMAL, RANGEFINDER }
enum class WatermarkPosition { BOTTOM_LEFT, BOTTOM_RIGHT, TOP_LEFT, TOP_RIGHT }

/** Built-in looks; RANGEFINDER is an original homage and does not use third-party marks. */
enum class PhotoLookPreset(val title: String, val shortLabel: String) {
    NATURAL("ナチュラル", "STD"),
    FILM_35MM("写ルンです・フィルム風", "FILM"),
    CCD_Y2K("平成レトロ・CCD", "CCD"),
    SOFT_KOREAN("淡色・韓国カフェ風", "CAFE"),
    CINEMATIC("シネマティック", "CINE"),
    DREAMY("夢かわ・ソフトフォーカス", "DREAM"),
    VHS("VHS・ビデオテープ風", "VHS"),
    RANGEFINDER("レンジファインダー", "RF");

    fun createRecipe(): PhotoRecipe = PhotoRecipe(
        name = title,
        lookPreset = this,
        exposureStops = if (this == SOFT_KOREAN) 0.55f else 0f,
        grainAmount = when (this) {
            FILM_35MM -> 0.64f
            CCD_Y2K -> 0.38f
            RANGEFINDER -> 0.22f
            SOFT_KOREAN -> 0.04f
            CINEMATIC -> 0.14f
            DREAMY -> 0.08f
            VHS -> 0.28f
            NATURAL -> 0f
        },
        vignetteAmount = when (this) {
            FILM_35MM -> 0.46f
            CCD_Y2K -> 0.28f
            RANGEFINDER -> 0.34f
            SOFT_KOREAN -> 0.02f
            CINEMATIC -> 0.28f
            DREAMY -> 0.08f
            VHS -> 0.12f
            NATURAL -> 0f
        },
        halationAmount = when (this) {
            FILM_35MM -> 0.58f
            CCD_Y2K -> 0.34f
            RANGEFINDER -> 0.42f
            SOFT_KOREAN -> 0.12f
            CINEMATIC -> 0.24f
            DREAMY -> 0.72f
            VHS -> 0.08f
            NATURAL -> 0f
        },
        watermark = if (this == RANGEFINDER) WatermarkStyle.RANGEFINDER else WatermarkStyle.NONE,
        dateStampEnabled = this == CCD_Y2K || this == VHS,
    )
}

/** A portable set of photo adjustments and output preferences. */
data class PhotoRecipe(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Natural",
    val exposureStops: Float = 0f,
    val grainAmount: Float = 0f,
    val vignetteAmount: Float = 0f,
    val halationAmount: Float = 0f,
    val watermark: WatermarkStyle = WatermarkStyle.NONE,
    val keepGps: Boolean = false,
    val blurRadius: Float = 18f,
    val lookPreset: PhotoLookPreset = PhotoLookPreset.NATURAL,
    val dateStampEnabled: Boolean = false,
    val watermarkText: String = "YOHAKU",
    val photographerName: String = "",
    val showCameraModel: Boolean = true,
    val showLensFocalLength: Boolean = true,
    val showAperture: Boolean = true,
    val showShutterSpeed: Boolean = true,
    val showIso: Boolean = true,
    val showEv: Boolean = false,
    val showDateTime: Boolean = true,
    val showLutName: Boolean = false,
    val showLocation: Boolean = false,
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_LEFT,
    val watermarkScale: Float = 1f,
    val watermarkColor: Int = -1,
    val frameEnabled: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Recipe id must not be blank" }
        require(name.isNotBlank() && name.length <= MAX_NAME_LENGTH) {
            "Recipe name must contain 1-$MAX_NAME_LENGTH characters"
        }
        require(exposureStops.isFinite() && exposureStops in EXPOSURE_MIN..EXPOSURE_MAX) {
            "Exposure must be finite and between $EXPOSURE_MIN and $EXPOSURE_MAX"
        }
        require(grainAmount.isFinite() && grainAmount in AMOUNT_MIN..AMOUNT_MAX) {
            "Grain amount must be finite and between $AMOUNT_MIN and $AMOUNT_MAX"
        }
        require(vignetteAmount.isFinite() && vignetteAmount in AMOUNT_MIN..AMOUNT_MAX) {
            "Vignette amount must be finite and between $AMOUNT_MIN and $AMOUNT_MAX"
        }
        require(halationAmount.isFinite() && halationAmount in AMOUNT_MIN..AMOUNT_MAX) {
            "Halation amount must be finite and between $AMOUNT_MIN and $AMOUNT_MAX"
        }
        require(blurRadius.isFinite() && blurRadius in BLUR_MIN..BLUR_MAX) {
            "Blur radius must be finite and between $BLUR_MIN and $BLUR_MAX"
        }
        require(watermarkScale.isFinite() && watermarkScale in WATERMARK_SCALE_MIN..WATERMARK_SCALE_MAX) {
            "Watermark scale must be finite and between $WATERMARK_SCALE_MIN and $WATERMARK_SCALE_MAX"
        }
        require(watermarkText.length <= MAX_WATERMARK_TEXT_LENGTH && photographerName.length <= MAX_AUTHOR_LENGTH) {
            "Watermark text is too long"
        }
    }

    /** Encodes this recipe as a versioned, portable JSON object. */
    fun encodeRecipe(): String = toJsonObject().toString()

    internal fun toJsonObject(): JSONObject = JSONObject()
        .put("version", RECIPE_VERSION)
        .put("id", id)
        .put("name", name)
        .put("exposureStops", exposureStops.toDouble())
        .put("grainAmount", grainAmount.toDouble())
        .put("vignetteAmount", vignetteAmount.toDouble())
        .put("halationAmount", halationAmount.toDouble())
        .put("watermark", watermark.name)
        .put("keepGps", keepGps)
        .put("blurRadius", blurRadius.toDouble())
        .put("lookPreset", lookPreset.name)
        .put("dateStampEnabled", dateStampEnabled)
        .put("watermarkText", watermarkText)
        .put("photographerName", photographerName)
        .put("showCameraModel", showCameraModel)
        .put("showLensFocalLength", showLensFocalLength)
        .put("showAperture", showAperture)
        .put("showShutterSpeed", showShutterSpeed)
        .put("showIso", showIso)
        .put("showEv", showEv)
        .put("showDateTime", showDateTime)
        .put("showLutName", showLutName)
        .put("showLocation", showLocation)
        .put("watermarkPosition", watermarkPosition.name)
        .put("watermarkScale", watermarkScale.toDouble())
        .put("watermarkColor", watermarkColor)
        .put("frameEnabled", frameEnabled)

    companion object {
        /** Decodes v1/v2 and v3 recipe JSON, clamping finite numeric inputs to supported ranges. */
        fun decodeRecipe(json: String): PhotoRecipe {
            try {
                val obj = JSONObject(json)
                val version = obj.getInt("version")
                require(version in 1..RECIPE_VERSION) { "Unsupported recipe version" }
                val rawName = requiredString(obj, "name").trim()
                require(rawName.isNotEmpty()) { "Recipe name must not be blank" }
                val name = rawName.take(MAX_NAME_LENGTH)
                val id = requiredString(obj, "id").also {
                    require(it.isNotBlank()) { "Recipe id must not be blank" }
                }
                val watermark = WatermarkStyle.valueOf(requiredString(obj, "watermark"))
                val keepGps = obj.get("keepGps") as? Boolean
                    ?: throw IllegalArgumentException("keepGps must be a boolean")
                val lookPreset = if (version >= 2) {
                    PhotoLookPreset.valueOf(requiredString(obj, "lookPreset"))
                } else PhotoLookPreset.NATURAL
                val dateStampEnabled = if (version >= 2) requiredBoolean(obj, "dateStampEnabled") else false
                fun bool(key: String, default: Boolean) = if (obj.has(key)) requiredBoolean(obj, key) else default
                fun text(key: String, default: String, limit: Int) =
                    (if (obj.has(key)) requiredString(obj, key) else default).take(limit)

                return PhotoRecipe(
                    id = id,
                    name = name,
                    exposureStops = requiredFloat(obj, "exposureStops", EXPOSURE_MIN, EXPOSURE_MAX),
                    grainAmount = requiredFloat(obj, "grainAmount", AMOUNT_MIN, AMOUNT_MAX),
                    vignetteAmount = requiredFloat(obj, "vignetteAmount", AMOUNT_MIN, AMOUNT_MAX),
                    halationAmount = requiredFloat(obj, "halationAmount", AMOUNT_MIN, AMOUNT_MAX),
                    watermark = watermark,
                    keepGps = keepGps,
                    blurRadius = requiredFloat(obj, "blurRadius", BLUR_MIN, BLUR_MAX),
                    lookPreset = lookPreset,
                    dateStampEnabled = dateStampEnabled,
                    watermarkText = text("watermarkText", "YOHAKU", MAX_WATERMARK_TEXT_LENGTH),
                    photographerName = text("photographerName", "", MAX_AUTHOR_LENGTH),
                    showCameraModel = bool("showCameraModel", true),
                    showLensFocalLength = bool("showLensFocalLength", true),
                    showAperture = bool("showAperture", true),
                    showShutterSpeed = bool("showShutterSpeed", true),
                    showIso = bool("showIso", true),
                    showEv = bool("showEv", false),
                    showDateTime = bool("showDateTime", true),
                    showLutName = bool("showLutName", false),
                    showLocation = bool("showLocation", false),
                    watermarkPosition = if (obj.has("watermarkPosition")) WatermarkPosition.valueOf(requiredString(obj, "watermarkPosition")) else WatermarkPosition.BOTTOM_LEFT,
                    watermarkScale = if (obj.has("watermarkScale")) requiredFloat(obj, "watermarkScale", WATERMARK_SCALE_MIN, WATERMARK_SCALE_MAX) else 1f,
                    watermarkColor = if (obj.has("watermarkColor")) (obj.get("watermarkColor") as? Number)?.toInt()
                        ?: throw IllegalArgumentException("watermarkColor must be a number") else -1,
                    frameEnabled = bool("frameEnabled", false),
                )
            } catch (e: Exception) {
                if (e is IllegalArgumentException && e.message?.startsWith("Invalid recipe JSON:") == true) {
                    throw e
                }
                throw IllegalArgumentException("Invalid recipe JSON: ${e.message ?: "malformed input"}", e)
            }
        }

        private fun requiredString(obj: JSONObject, key: String): String =
            obj.get(key) as? String ?: throw IllegalArgumentException("$key must be a string")

        private fun requiredBoolean(obj: JSONObject, key: String): Boolean =
            obj.get(key) as? Boolean ?: throw IllegalArgumentException("$key must be a boolean")

        private fun requiredFloat(obj: JSONObject, key: String, min: Float, max: Float): Float {
            val value = obj.get(key) as? Number
                ?: throw IllegalArgumentException("$key must be a number")
            val number = value.toDouble()
            require(number.isFinite()) { "$key must be finite" }
            return number.coerceIn(min.toDouble(), max.toDouble()).toFloat()
        }
    }
}

/** SharedPreferences-backed recipe collection with portable JSON import/export. */
class RecipeStore(context: Context) {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    /** Returns recipes in their stored order. */
    @Synchronized
    fun list(): List<PhotoRecipe> = readStored().toList()

    /** Adds a recipe, or replaces the existing recipe with the same id. */
    @Synchronized
    fun save(recipe: PhotoRecipe) {
        val recipes = readStored().toMutableList()
        val existingIndex = recipes.indexOfFirst { it.id == recipe.id }
        if (existingIndex >= 0) {
            recipes[existingIndex] = recipe
        } else {
            require(recipes.size < MAX_RECIPE_COUNT) { "Recipe limit ($MAX_RECIPE_COUNT) reached" }
            recipes.add(recipe)
        }
        writeStored(recipes)
    }

    /** Removes a recipe by id and reports whether one was present. */
    @Synchronized
    fun delete(id: String): Boolean {
        val recipes = readStored().toMutableList()
        val removed = recipes.removeAll { it.id == id }
        if (removed) writeStored(recipes)
        return removed
    }

    /** Exports all saved recipes in the portable, versioned collection format. */
    @Synchronized
    fun exportJson(): String = encodeCollection(readStored())

    /** Validates a complete portable collection before changing preferences, then merges it by id. */
    @Synchronized
    fun importJson(json: String): List<PhotoRecipe> {
        val imported = decodeCollection(json)
        require(imported.size <= MAX_RECIPE_COUNT) { "Import exceeds recipe limit ($MAX_RECIPE_COUNT)" }
        val merged = LinkedHashMap<String, PhotoRecipe>()
        readStored().forEach { merged[it.id] = it }
        imported.forEach { merged[it.id] = it }
        require(merged.size <= MAX_RECIPE_COUNT) { "Import would exceed recipe limit ($MAX_RECIPE_COUNT)" }
        val result = merged.values.toList()
        writeStored(result)
        return result
    }

    private fun readStored(): List<PhotoRecipe> {
        val json = preferences.getString(STORAGE_KEY, null) ?: return emptyList()
        return decodeCollection(json)
    }

    private fun writeStored(recipes: List<PhotoRecipe>) {
        require(recipes.size <= MAX_RECIPE_COUNT) { "Recipe limit ($MAX_RECIPE_COUNT) exceeded" }
        check(preferences.edit().putString(STORAGE_KEY, encodeCollection(recipes)).commit()) {
            "Unable to save recipes"
        }
    }

    private fun encodeCollection(recipes: List<PhotoRecipe>): String {
        val array = JSONArray()
        recipes.forEach { array.put(it.toJsonObject()) }
        return JSONObject()
            .put("format", COLLECTION_FORMAT)
            .put("version", COLLECTION_VERSION)
            .put("recipes", array)
            .toString()
    }

    private fun decodeCollection(json: String): List<PhotoRecipe> {
        try {
            val root = JSONObject(json)
            require(root.get("format") == COLLECTION_FORMAT) { "Unrecognized recipe collection format" }
            require(root.getInt("version") == COLLECTION_VERSION) { "Unsupported collection version" }
            val array = root.get("recipes") as? JSONArray
                ?: throw IllegalArgumentException("recipes must be an array")
            require(array.length() <= MAX_RECIPE_COUNT) { "Collection exceeds recipe limit ($MAX_RECIPE_COUNT)" }

            val recipes = ArrayList<PhotoRecipe>(array.length())
            val ids = HashSet<String>()
            for (index in 0 until array.length()) {
                val item = array.get(index) as? JSONObject
                    ?: throw IllegalArgumentException("Recipe at index $index must be an object")
                val recipe = PhotoRecipe.decodeRecipe(item.toString())
                require(ids.add(recipe.id)) { "Duplicate recipe id: ${recipe.id}" }
                recipes.add(recipe)
            }
            return recipes
        } catch (e: Exception) {
            if (e is IllegalArgumentException && e.message?.startsWith("Invalid recipe collection JSON:") == true) {
                throw e
            }
            throw IllegalArgumentException("Invalid recipe collection JSON: ${e.message ?: "malformed input"}", e)
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "yohaku_photo_recipes"
        private const val STORAGE_KEY = "recipe_collection_v1"
        private const val COLLECTION_FORMAT = "yohaku-photo-recipes"
        private const val COLLECTION_VERSION = 1
        const val MAX_RECIPE_COUNT = 100
    }
}

private const val RECIPE_VERSION = 3
private const val MAX_NAME_LENGTH = 80
private const val MAX_WATERMARK_TEXT_LENGTH = 64
private const val MAX_AUTHOR_LENGTH = 80
private const val EXPOSURE_MIN = -4f
private const val EXPOSURE_MAX = 4f
private const val AMOUNT_MIN = 0f
private const val AMOUNT_MAX = 1f
private const val BLUR_MIN = 0f
private const val BLUR_MAX = 100f
private const val WATERMARK_SCALE_MIN = 0.5f
private const val WATERMARK_SCALE_MAX = 2f
