package com.bodyfitness.app.llm

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** A model repository as Hugging Face's model list describes it: names of files, but no sizes. */
data class HubRepo(
  /** `owner/name`. */
  val id: String,
  /** The commit the list was taken at. */
  val revision: String?,
  val downloads: Long,
  val license: String?,
  val pipelineTag: String?,
  /** True when downloading needs a Hugging Face account and accepting the model's terms. */
  val gated: Boolean,
  /** Paths of the repository's `.litertlm` files. */
  val modelPaths: List<String>,
) {
  val owner: String
    get() = id.substringBefore('/')

  val name: String
    get() = id.substringAfter('/')
}

/** One `.litertlm` file of a repository, with what the downloader needs to fetch and check it. */
data class HubFile(val path: String, val sizeBytes: Long, val sha256: String) {
  val fileName: String
    get() = path.substringAfterLast('/')

  /** False for builds made for one chip family, which other phones cannot load. */
  val generic: Boolean
    get() = !HubRules.isChipSpecific(fileName)
}

/** A repository at one commit, with the model files it holds there. */
data class HubRepoDetails(val id: String, val revision: String, val license: String?, val gated: Boolean, val files: List<HubFile>) {
  val owner: String
    get() = id.substringBefore('/')

  val name: String
    get() = id.substringAfter('/')
}

/** Where a pasted link points: a repository, and maybe a commit or branch and one file in it. */
data class HubLink(val repo: String, val revision: String? = null, val path: String? = null)

/** A failure to show the user as it is. */
class HubException(message: String) : IOException(message)

/** The rules that decide which Hugging Face models and files the app offers. Pure, for testing. */
object HubRules {
  /** The LiteRT team's own page: the models converted and published by the runtime's makers. */
  const val COMMUNITY = "litert-community"

  /**
   * Builds for one chip (Google Tensor, MediaTek, Qualcomm, Intel, Apple), for the graphics chip
   * only, or for the web. The app runs models on the processor, which these may not support.
   */
  private val chipSpecific =
    Regex(
      "(?i)(tensor[_-]?g\\d|mediatek|qualcomm|coreai|qcs\\d{3,4}|(^|[._-])(mt\\d{4}|sm\\d{4}|intel|npu|web|gpu)([._-]|$))"
    )

  /**
   * Repositories that are not chat models (speech, text recognition, images, embeddings, coding,
   * translation, safety filters, untuned base models) or are builds for one chip.
   */
  private val notChat =
    Regex(
      "(?i)(embed|transcri|speech|whisper|parakeet|moonshine|kokoro|translat|coder|docling|proofread|summariz|ocr|" +
        "shield|guard|functiongemma|decider|lora|demo|audio|omni|flux|image|tensor|(^|[^a-z])(asr|tts|npu|base)([^a-z]|$))"
    )

  private val chatPipelines = setOf("text-generation", "image-text-to-text")

  /** "Qwen3-1.7B", "gemma-4-E2B-it", "Qwen4-35B-A3B" (the larger figure counts). */
  private val parameterCount = Regex("(?i)(?<![a-z0-9.])e?(\\d+(?:\\.\\d+)?)b(?![a-z0-9])")

  /** Memory sizes phones are sold with, smallest first. */
  private val memoryTiers = listOf(3, 4, 6, 8, 12, 16, 24)

  private const val GIB = 1024.0 * 1024.0 * 1024.0

  /**
   * The share of a phone's memory a model file may take. Matches the catalog's measured tiers:
   * Qwen3 0.6B on 3 GB, Gemma 4 E2B (2.3 GiB) on 6 GB and Gemma 4 E4B (3.2 GiB) on 12 GB.
   */
  private const val FILE_SHARE_OF_MEMORY = 0.4

  private val repoId = Regex("[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9._-]+")
  private val notRepoOwners = setOf("datasets", "spaces", "docs", "api", "models", "settings", "login", "join", "collections", "papers", "blog", "organizations")

  fun isChipSpecific(fileName: String): Boolean = chipSpecific.containsMatchIn(fileName)

  /** The model's size in billions of parameters as its name gives it, or null if it does not. */
  fun parametersBillions(name: String): Double? =
    parameterCount.findAll(name).mapNotNull { it.groupValues[1].toDoubleOrNull() }.maxOrNull()

  /** The smallest phone memory (as sold) that should hold a model file of [sizeBytes], or null if none. */
  fun estimatedMinRamGb(sizeBytes: Long): Int? = memoryTiers.firstOrNull { tier -> sizeBytes <= tier * FILE_SHARE_OF_MEMORY * GIB }

  fun isTooHeavy(sizeBytes: Long, deviceRamGb: Int): Boolean = estimatedMinRamGb(sizeBytes)?.let { it > deviceRamGb } ?: true

  /**
   * Whether the browse list shows [repo]: a chat model anyone can download, with at least one file
   * that runs on any phone and is not already in the app's own list, and not obviously far too big.
   */
  fun browsable(repo: HubRepo, catalogFileNames: Set<String>, deviceRamGb: Int): Boolean {
    if (repo.gated) return false
    if (repo.pipelineTag != null && repo.pipelineTag !in chatPipelines) return false
    if (notChat.containsMatchIn(repo.name)) return false
    val params = parametersBillions(repo.name)
    if (params != null && params > deviceRamGb * 0.75) return false
    return repo.modelPaths.any { path -> offered(path, catalogFileNames) }
  }

  /** Whether the browse list offers the file at [path]. */
  fun offered(path: String, catalogFileNames: Set<String>): Boolean {
    val name = path.substringAfterLast('/')
    return !isChipSpecific(name) && name !in catalogFileNames
  }

  /**
   * Reads a pasted Hugging Face address or an `owner/name` repository id. Returns null for
   * anything else, so the same box can also search the list.
   */
  fun parseLink(text: String): HubLink? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val withoutScheme = trimmed.removePrefix("https://").removePrefix("http://").removePrefix("www.")
    val onSite = listOf("huggingface.co/", "hf.co/").firstOrNull { withoutScheme.startsWith(it, ignoreCase = true) }
    val rest =
      when {
        onSite != null -> withoutScheme.substring(onSite.length)
        // A bare id: two parts and no other slashes or dots before the first slash, so "a.com/x" is not one.
        repoId.matches(trimmed) && !trimmed.substringBefore('/').contains('.') -> trimmed
        else -> return null
      }
    val segments =
      runCatching { rest.substringBefore('#').substringBefore('?').split('/').filter { it.isNotEmpty() }.map(::decode) }
        .getOrElse { return null }
    if (segments.size < 2) return null
    val repo = "${segments[0]}/${segments[1]}"
    if (!repoId.matches(repo) || segments[0].lowercase() in notRepoOwners) return null
    if (segments.size >= 4 && segments[2] in setOf("blob", "resolve", "raw", "tree")) {
      val path = segments.drop(4).joinToString("/").takeIf { it.isNotEmpty() && segments[2] != "tree" }
      return HubLink(repo, revision = segments[3], path = path)
    }
    return HubLink(repo)
  }

  /**
   * The name to store a downloaded file under: its own name when free, else one prefixed with the
   * repository's name (several repositories call their file `model.litertlm`). Null when both are
   * taken, which means this file is already on the phone.
   */
  fun localFileName(repo: String, path: String, taken: Set<String>): String? {
    val base = path.substringAfterLast('/')
    return listOf(base, "${repo.substringAfter('/')}--$base").firstOrNull { it !in taken }
  }

  /** The download address of [path] in [repo], pinned to the commit [revision]. */
  fun downloadUrl(repo: String, revision: String, path: String): String =
    "https://huggingface.co/$repo/resolve/$revision/" + path.split('/').joinToString("/") { encode(it) }

  internal fun encode(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

  // URLDecoder turns '+' into a space, which is not what a path means by it.
  private fun decode(segment: String): String = URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
}

/** Reads Hugging Face's public model API. Only public, ungated models: no account is used. */
@Singleton
class HubClient @Inject constructor() {

  /** The chat models of [HubRules.COMMUNITY], most downloaded first, before [HubRules.browsable] filters them. */
  suspend fun communityModels(): List<HubRepo> = withContext(Dispatchers.IO) { parseList(get(LIST_URL)) }

  /** The model files of [repo] at [revision] (a commit, or a branch such as "main"). */
  suspend fun details(repo: String, revision: String? = null): HubRepoDetails =
    withContext(Dispatchers.IO) {
      val rev = HubRules.encode(revision ?: "main")
      parseDetails(get("$API/models/$repo/revision/$rev?blobs=true"))
    }

  private fun get(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
      connection.connectTimeout = TIMEOUT_MS
      connection.readTimeout = TIMEOUT_MS
      connection.setRequestProperty("User-Agent", "BodyFitness-Android")
      connection.setRequestProperty("Accept", "application/json")
      return when (val code = connection.responseCode) {
        HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
        // Hugging Face answers 401 rather than 404 for a repository that does not exist, so it does not reveal private ones.
        HttpURLConnection.HTTP_UNAUTHORIZED,
        HttpURLConnection.HTTP_FORBIDDEN,
        HttpURLConnection.HTTP_NOT_FOUND -> throw HubException("Hugging Face has no public model at that address. Check the link.")
        HTTP_TOO_MANY_REQUESTS -> throw HubException("Hugging Face is busy. Try again in a minute.")
        else -> throw HubException("Hugging Face answered with HTTP $code. Try again later.")
      }
    } finally {
      connection.disconnect()
    }
  }

  companion object {
    private const val API = "https://huggingface.co/api"
    private const val TIMEOUT_MS = 20_000
    private const val HTTP_TOO_MANY_REQUESTS = 429

    // About 130 KB compressed for every repository of the page; the expand list keeps it to what the app reads.
    private val LIST_URL =
      "$API/models?author=${HubRules.COMMUNITY}&sort=downloads&direction=-1&limit=1000&" +
        listOf("siblings", "sha", "gated", "downloads", "pipeline_tag", "tags").joinToString("&") { "expand%5B%5D=$it" }

    private val json = Json { ignoreUnknownKeys = true }

    fun parseList(text: String): List<HubRepo> =
      json.decodeFromString<List<ApiModel>>(text).map { model ->
        HubRepo(
          id = model.id,
          revision = model.sha,
          downloads = model.downloads,
          license = model.license,
          pipelineTag = model.pipelineTag,
          gated = model.isGated,
          modelPaths = model.siblings.map { it.rfilename }.filter { it.endsWith(ModelStore.MODEL_SUFFIX) },
        )
      }

    fun parseDetails(text: String): HubRepoDetails {
      val model = json.decodeFromString<ApiModel>(text)
      val revision = model.sha ?: throw HubException("Hugging Face did not say which version of ${model.id} this is.")
      return HubRepoDetails(
        id = model.id,
        revision = revision,
        license = model.license,
        gated = model.isGated,
        files =
          model.siblings.mapNotNull { sibling ->
            val sha = sibling.lfs?.sha256
            val size = sibling.lfs?.size ?: sibling.size
            // Without a checksum the download could not be checked, so the file is not offered.
            if (!sibling.rfilename.endsWith(ModelStore.MODEL_SUFFIX) || sha == null || size == null || size <= 0) null
            else HubFile(sibling.rfilename, size, sha.lowercase())
          },
      )
    }
  }
}

@Serializable
private data class ApiModel(
  val id: String,
  val sha: String? = null,
  /** false, or "auto" / "manual" when an account is needed. */
  val gated: JsonElement? = null,
  val downloads: Long = 0,
  @SerialName("pipeline_tag") val pipelineTag: String? = null,
  val tags: List<String> = emptyList(),
  val siblings: List<ApiSibling> = emptyList(),
) {
  val isGated: Boolean
    get() {
      val value = gated as? JsonPrimitive ?: return false
      return value !is JsonNull && value.booleanOrNull != false
    }

  val license: String?
    get() = tags.firstOrNull { it.startsWith("license:") }?.removePrefix("license:")
}

@Serializable private data class ApiSibling(val rfilename: String, val size: Long? = null, val lfs: ApiLfs? = null)

@Serializable private data class ApiLfs(val sha256: String? = null, val size: Long? = null)
