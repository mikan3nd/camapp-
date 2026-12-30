package jp.mikan3nd.yohaku

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Available watermark treatments for a photo recipe. */
enum class WatermarkStyle { NONE, CLASSIC, TECH, MINIMAL, RANGEFINDER }

/** Built-in looks; RANGEFINDER is an original homage and does not use third-party marks. */
enum class PhotoLookPreset(val title: String, val shortLabel: String) {
    NATURAL("ナチュラル", "STD"),
    FILM_35MM("35mmフィルム", "FILM"),
    CCD_Y2K("CCD / Y2K", "CCD"),
    RANGEFINDER("レンジファインダー", "RF");

    fun createRecipe(): PhotoRecipe = PhotoRecipe(
        name = title,
        lookPreset = this,
        grainAmount = when (this) {
            FILM_35MM -> 0.24f
            CCD_Y2K -> 0.13f
            RANGEFINDER -> 0.06f
            NATURAL -> 0f
        },
        vignetteAmount = when (this) {
            FILM_35MM -> 0.20f
            CCD_Y2K -> 0.10f
            RANGEFINDER -> 0.16f
            NATURAL -> 0f
        },
        halationAmount = when (this) {
            FILM_35MM -> 0.24f
            CCD_Y2K -> 0.12f
            RANGEFINDER -> 0.22f
            NATURAL -> 0f
        },
        watermark = if (this == RANGEFINDER) WatermarkStyle.RANGEFINDER else WatermarkStyle.NONE,
        dateStampEnabled = this == CCD_Y2K,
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

    companion object {
        /** Decodes one versioned recipe JSON object, clamping finite numeric inputs to supported ranges. */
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
                val dateStampEnabled = if (version >= 2) {
                    obj.get("dateStampEnabled") as? Boolean
                        ?: throw IllegalArgumentException("dateStampEnabled must be a boolean")
                } else false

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

    /**
     * Validates a complete portable collection before changing preferences, then merges it by id.
     * Imported ids replace matching saved recipes; new ids are appended.
     */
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

        private const val RECIPE_VERSION = 2
private const val MAX_NAME_LENGTH = 80
private const val EXPOSURE_MIN = -4f
private const val EXPOSURE_MAX = 4f
private const val AMOUNT_MIN = 0f
private const val AMOUNT_MAX = 1f
private const val BLUR_MIN = 0f
private const val BLUR_MAX = 100f
