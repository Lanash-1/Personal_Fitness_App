package com.bodyfitness.app.llm

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How many of the coach's tools a model can be trusted with. */
enum class ToolProfile { NONE, LITE, FULL }

@Serializable
data class CatalogSampler(val topK: Int, val topP: Double, val temperature: Double) {
  fun toSettings() = SamplerSettings(topK = topK, topP = topP, temperature = temperature)
}

/** A model file the app can download and check: a catalog entry or a file from Hugging Face. */
interface DownloadableModel {
  val id: String
  val name: String
  val url: String
  /** The file's name in the models folder. */
  val fileName: String
  val sizeBytes: Long
  val sha256: String

  /**
   * Storage the model occupies once it has been used: the file itself plus the prepared copy of
   * its weights the runtime caches on first load, which is about the same size again.
   */
  val storageBytes: Long
    get() = sizeBytes * 2
}

/** A model the app knows how to download. Entries live in `assets/models.json`. */
@Serializable
data class CatalogModel(
  override val id: String,
  override val name: String,
  val summary: String,
  override val url: String,
  override val fileName: String,
  override val sizeBytes: Long,
  override val sha256: String,
  val license: String,
  /** Nominal device memory (as marketed: 4, 6, 8, 12 GB) this model needs to run comfortably. */
  val minRamGb: Int,
  val toolProfile: ToolProfile,
  val maxTokens: Int? = null,
  val sampler: CatalogSampler? = null,
) : DownloadableModel

@Serializable
private data class CatalogFile(val version: Int, val models: List<CatalogModel>)

/**
 * A model file present on this device: a catalog download, a file downloaded from Hugging Face, or
 * a file the user imported.
 */
data class InstalledModel(
  val id: String,
  val displayName: String,
  val file: File,
  val sizeBytes: Long,
  /** Null for files the catalog does not know. */
  val catalog: CatalogModel?,
  /** Where a file downloaded from Hugging Face came from; null for the others. */
  val hub: HubModel? = null,
) {
  /** Models nobody has checked with the coach get the basic tools at most. */
  val toolProfile: ToolProfile
    get() = catalog?.toolProfile ?: ToolProfile.LITE

  companion object {
    const val IMPORT_PREFIX = "import:"
    const val HUB_PREFIX = "hf:"
  }
}

@Singleton
class ModelCatalog @Inject constructor(@ApplicationContext private val context: Context) {

  val models: List<CatalogModel> by lazy {
    val text = context.assets.open("models.json").bufferedReader().use { it.readText() }
    parse(text)
  }

  fun byId(id: String): CatalogModel? = models.firstOrNull { it.id == id }

  fun byFileName(fileName: String): CatalogModel? = models.firstOrNull { it.fileName == fileName }

  companion object {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<CatalogModel> {
      val models = json.decodeFromString<CatalogFile>(text).models
      require(models.map { it.id }.distinct().size == models.size) { "Duplicate model id in catalog" }
      require(models.map { it.fileName }.distinct().size == models.size) { "Duplicate file name in catalog" }
      return models
    }
  }
}
