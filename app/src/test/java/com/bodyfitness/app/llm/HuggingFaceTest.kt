package com.bodyfitness.app.llm

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HubRulesTest {

  private val shipped: List<CatalogModel> = ModelCatalog.parse(File("src/main/assets/models.json").readText())
  private val catalogFileNames = shipped.map { it.fileName }.toSet()

  private fun repo(
    id: String,
    vararg paths: String,
    pipelineTag: String? = "text-generation",
    gated: Boolean = false,
  ) = HubRepo(id = id, revision = "a".repeat(40), downloads = 1, license = "apache-2.0", pipelineTag = pipelineTag, gated = gated, modelPaths = paths.toList())

  @Test
  fun `builds for one chip, the graphics chip or the web are recognised`() {
    val chipSpecific =
      listOf(
        "gemma-4-E2B-it-gpu.litertlm",
        "gemma-4-E2B-it-web.litertlm",
        "gemma-4-E2B-it_Google_Tensor_G5.litertlm",
        "gemma-4-E2B-it_Qualcomm_QCS8275.litertlm",
        "gemma-4-E2B-it_NPU_Uncompiled.litertlm",
        "gemma-4-E2B-it_coreai_4k.litertlm",
        "Qwen3-0.6B.mediatek.mt6993.litertlm",
        "Gemma3-1B-IT_q4_ekv1280_mt6989.litertlm",
        "LFM2.5-1.2B-Instruct_Qualcomm_SM8850.litertlm",
        "gemma3-270m-it-q8.qualcomm.sm8550.litertlm",
        "gemma4-12B-it-Intel_LNL_NPU.litertlm",
        "Qwen3.5-4B_int8_gpu_composite_v0190.litertlm",
        "LFM2.5-1.2B-Instruct_int4_gpu.litertlm",
      )
    for (name in chipSpecific) assertTrue(name, HubRules.isChipSpecific(name))

    val generic =
      listOf(
        "gemma-4-E2B-it.litertlm",
        "Qwen3_1.7B.litertlm",
        "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        "Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm",
        "qwen3_4b_mixed_int4.litertlm",
        "SmolLM2_360M_instruct.litertlm",
        "model.litertlm",
        "Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.litertlm",
      )
    for (name in generic) assertFalse(name, HubRules.isChipSpecific(name))
  }

  @Test
  fun `model size is read from the name`() {
    assertEquals(1.7, HubRules.parametersBillions("Qwen3-1.7B")!!, 0.0)
    assertEquals(2.0, HubRules.parametersBillions("gemma-4-E2B-it-litert-lm")!!, 0.0)
    assertEquals(0.8, HubRules.parametersBillions("Qwen3.5-0.8B")!!, 0.0)
    // A mixture of experts needs memory for all of it, not the active part.
    assertEquals(35.0, HubRules.parametersBillions("Qwen4-35B-A3B")!!, 0.0)
    assertEquals(120.0, HubRules.parametersBillions("gpt-oss-120b")!!, 0.0)
    assertEquals(4.0, HubRules.parametersBillions("Spark-X2.6-4B")!!, 0.0)
    assertNull(HubRules.parametersBillions("SmolLM2-360M-Instruct"))
    assertNull(HubRules.parametersBillions("Phi-4-mini-instruct"))
  }

  @Test
  fun `the memory estimate from file size agrees with the catalog's measured tiers`() {
    for (model in shipped) assertEquals(model.id, model.minRamGb, HubRules.estimatedMinRamGb(model.sizeBytes))
  }

  @Test
  fun `a file too big for any phone is too heavy everywhere`() {
    assertNull(HubRules.estimatedMinRamGb(40_000_000_000))
    assertTrue(HubRules.isTooHeavy(40_000_000_000, deviceRamGb = 24))
    assertFalse(HubRules.isTooHeavy(977_184_032, deviceRamGb = 6))
  }

  @Test
  fun `the browse list keeps chat models anyone can download`() {
    assertTrue(HubRules.browsable(repo("litert-community/Qwen3-1.7B", "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", "Qwen3_1.7B.litertlm"), catalogFileNames, 6))
    // Gemma 4 repositories carry no pipeline tag.
    assertTrue(HubRules.browsable(repo("litert-community/gemma-4-12B-it-litert-lm", "gemma-4-12B-it.litertlm", pipelineTag = null), catalogFileNames, 16))
    assertTrue(HubRules.browsable(repo("litert-community/Qwen2-VL-2B", "Qwen2-VL-2B.litertlm", pipelineTag = "image-text-to-text"), catalogFileNames, 6))
  }

  @Test
  fun `the browse list leaves out what the coach cannot use`() {
    val hidden =
      listOf(
        repo("litert-community/Gemma3-1B-IT", "Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm", gated = true),
        repo("litert-community/whisper-tiny", "whisper_tiny_30s_i8.litertlm", pipelineTag = "automatic-speech-recognition"),
        repo("litert-community/embeddinggemma-2-740m-litert-lm", "embeddinggemma-2-740m.litertlm", pipelineTag = null),
        repo("litert-community/Qwen2.5-Coder-3B-Instruct", "Qwen2.5_Coder_3B_It.litertlm"),
        repo("litert-community/LFM2.5-350M-Base", "LFM2.5-350M-Base.litertlm"),
        repo("litert-community/Unlimited-OCR-2", "model.litertlm", pipelineTag = "image-text-to-text"),
        repo("litert-community/PaddleOCR-VL-1.6", "PaddleOCR-VL-1.6.litertlm", pipelineTag = "image-text-to-text"),
        repo("litert-community/Shieldstral-1.0-3B", "Shieldstral-1.0-3B_int4.litertlm", pipelineTag = null),
        repo("litert-community/MediaPipe-TextProofreader-200M", "proofread_quant_200m.litertlm"),
        // Far too big for a 6 GB phone.
        repo("litert-community/Qwen4-35B-A3B", "qwen4-35b-a3b-q2.litertlm", pipelineTag = "image-text-to-text"),
        // Only builds for one chip.
        repo("litert-community/Gemma3-1B-IT-Tensor-NPU", "Gemma3-1B-IT_Google_Tensor_G4.litertlm"),
        repo("litert-community/LFM2.5-1.2B-Instruct", "LFM2.5-1.2B-Instruct_Qualcomm_SM8850.litertlm", "LFM2.5-1.2B-Instruct_int4_gpu.litertlm"),
        // Its only file for every phone is already in the app's own list.
        repo("litert-community/gemma-4-E2B-it-litert-lm", "gemma-4-E2B-it.litertlm", "gemma-4-E2B-it-gpu.litertlm", "gemma-4-E2B-it-web.litertlm", pipelineTag = null),
      )
    for (repo in hidden) assertFalse(repo.id, HubRules.browsable(repo, catalogFileNames, 6))
  }

  @Test
  fun `a bigger phone sees bigger models`() {
    val eightBillion = repo("litert-community/Qwen3-8B", "qwen3_8b_mixed_int4.litertlm")
    assertFalse(HubRules.browsable(eightBillion, catalogFileNames, 6))
    assertTrue(HubRules.browsable(eightBillion, catalogFileNames, 12))
  }

  @Test
  fun `links and repository ids are understood`() {
    assertEquals(HubLink("litert-community/Qwen3-1.7B"), HubRules.parseLink("https://huggingface.co/litert-community/Qwen3-1.7B"))
    assertEquals(HubLink("litert-community/Qwen3-1.7B"), HubRules.parseLink("  litert-community/Qwen3-1.7B  "))
    assertEquals(HubLink("litert-community/Qwen3-1.7B"), HubRules.parseLink("hf.co/litert-community/Qwen3-1.7B"))
    assertEquals(HubLink("litert-community/Qwen3-1.7B"), HubRules.parseLink("https://www.huggingface.co/litert-community/Qwen3-1.7B/discussions?status=open"))
    assertEquals(
      HubLink("litert-community/Qwen3-1.7B", revision = "main", path = "Qwen3_1.7B.litertlm"),
      HubRules.parseLink("https://huggingface.co/litert-community/Qwen3-1.7B/blob/main/Qwen3_1.7B.litertlm"),
    )
    assertEquals(
      HubLink("someone/My-Model", revision = "0123abc", path = "sub dir/my model.litertlm"),
      HubRules.parseLink("https://huggingface.co/someone/My-Model/resolve/0123abc/sub%20dir/my%20model.litertlm?download=true"),
    )
    // A folder of the repository is the repository.
    assertEquals(HubLink("someone/My-Model", revision = "main"), HubRules.parseLink("https://huggingface.co/someone/My-Model/tree/main/experimental"))
  }

  @Test
  fun `search words and other sites are not links`() {
    for (text in listOf("", "qwen", "gemma 4", "https://example.com/a/b", "example.com/a", "https://huggingface.co/litert-community", "https://huggingface.co/datasets/a/b", "https://huggingface.co/spaces/a/b", "a/b/c d", "https://huggingface.co/a/%zz")) {
      assertNull(text, HubRules.parseLink(text))
    }
  }

  @Test
  fun `a file keeps its own name unless that is taken`() {
    assertEquals("Qwen3_1.7B.litertlm", HubRules.localFileName("litert-community/Qwen3-1.7B", "Qwen3_1.7B.litertlm", emptySet()))
    assertEquals("VibeThinker-3B--model.litertlm", HubRules.localFileName("litert-community/VibeThinker-3B", "model.litertlm", setOf("model.litertlm")))
    assertEquals("b.litertlm", HubRules.localFileName("o/r", "folder/b.litertlm", emptySet()))
    assertNull(HubRules.localFileName("o/r", "model.litertlm", setOf("model.litertlm", "r--model.litertlm")))
  }

  @Test
  fun `download addresses are pinned to the commit and escaped`() {
    assertEquals(
      "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/3e71fdc616e563401dead2e0992fbf39c79390f6/Qwen3_1.7B.litertlm",
      HubRules.downloadUrl("litert-community/Qwen3-1.7B", "3e71fdc616e563401dead2e0992fbf39c79390f6", "Qwen3_1.7B.litertlm"),
    )
    assertEquals("https://huggingface.co/o/r/resolve/abc/sub%20dir/a%2Bb.litertlm", HubRules.downloadUrl("o/r", "abc", "sub dir/a+b.litertlm"))
  }
}

class HubClientParsingTest {

  /** Trimmed from Hugging Face's answer to the community list request. */
  private val list =
    """
    [
      {"_id":"1","id":"litert-community/gemma-4-E2B-it-litert-lm","gated":false,"sha":"ee5aff3ceb300961612fa38b314dd4ff8dfabea0","downloads":2049399,
       "tags":["litert-lm","license:apache-2.0"],
       "siblings":[{"rfilename":"README.md"},{"rfilename":"gemma-4-E2B-it.litertlm"},{"rfilename":"gemma-4-E2B-it-web.task"}]},
      {"_id":"2","id":"litert-community/Qwen3-1.7B","gated":false,"sha":"3e71fdc616e563401dead2e0992fbf39c79390f6","downloads":21757,
       "pipeline_tag":"text-generation","tags":["license:apache-2.0"],
       "siblings":[{"rfilename":"Qwen3_1.7B.litertlm"}]},
      {"_id":"3","id":"litert-community/Gemma3-1B-IT","gated":"auto","sha":"a9bd8564","downloads":12788,"pipeline_tag":"text-generation",
       "tags":["license:gemma"],"siblings":[{"rfilename":"Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm"}],"futureField":{"x":1}},
      {"_id":"4","id":"litert-community/no-files","gated":null,"downloads":3,"siblings":[]}
    ]
    """

  /** Trimmed from the answer for one repository with `blobs=true`. */
  private val details =
    """
    {"_id":"2","id":"litert-community/Qwen3-1.7B","gated":false,"sha":"3e71fdc616e563401dead2e0992fbf39c79390f6","pipeline_tag":"text-generation",
     "tags":["license:apache-2.0"],"cardData":{"license":"apache-2.0"},"usedStorage":2732075810,
     "siblings":[
       {"rfilename":".gitattributes","blobId":"x","size":1688},
       {"rfilename":"Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm","blobId":"y","size":977184032,
        "lfs":{"sha256":"2A72330B504A6596D53A2C00923C57173B10F1B83E6A541213FFEC08D1FC5DE8","size":977184032,"pointerSize":134}},
       {"rfilename":"Qwen3_1.7B.litertlm","blobId":"z","size":1754890240,
        "lfs":{"sha256":"e40599625f3e446d6522674586a40566d6a3a117af608f6e9ea46ac86d326461","size":1754890240,"pointerSize":135}},
       {"rfilename":"not-in-lfs.litertlm","blobId":"w","size":10}
     ]}
    """

  @Test
  fun `the list keeps each repository's model files, license and access`() {
    val repos = HubClient.parseList(list)
    assertEquals(4, repos.size)
    val gemma = repos[0]
    assertEquals(listOf("gemma-4-E2B-it.litertlm"), gemma.modelPaths)
    assertEquals("apache-2.0", gemma.license)
    assertNull(gemma.pipelineTag)
    assertFalse(gemma.gated)
    assertEquals("ee5aff3ceb300961612fa38b314dd4ff8dfabea0", gemma.revision)
    assertEquals("text-generation", repos[1].pipelineTag)
    assertTrue("\"auto\" means an account is needed", repos[2].gated)
    assertFalse("null means open", repos[3].gated)
    assertNull(repos[3].revision)
  }

  @Test
  fun `details give each model file's size and checksum, pinned to a commit`() {
    val repo = HubClient.parseDetails(details)
    assertEquals("3e71fdc616e563401dead2e0992fbf39c79390f6", repo.revision)
    assertEquals("apache-2.0", repo.license)
    assertEquals(listOf("Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", "Qwen3_1.7B.litertlm"), repo.files.map { it.path })
    val small = repo.files[0]
    assertEquals(977_184_032, small.sizeBytes)
    assertEquals("2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8", small.sha256)
    assertTrue(small.generic)
  }

  @Test
  fun `details without a commit are refused`() {
    assertThrows(HubException::class.java) { HubClient.parseDetails("""{"id":"o/r","siblings":[]}""") }
  }
}

class HubModelTest {

  @Test
  fun `a recorded model downloads from its pinned commit and keeps only its own fields`() {
    val model =
      HubModel(
        repo = "litert-community/VibeThinker-3B",
        revision = "43872cc0" + "0".repeat(32),
        path = "model.litertlm",
        fileName = "VibeThinker-3B--model.litertlm",
        sizeBytes = 2_000_000_000,
        sha256 = "ab".repeat(32),
        license = "mit",
      )
    assertEquals("hf:VibeThinker-3B--model.litertlm", model.id)
    assertEquals("VibeThinker-3B", model.name)
    assertEquals("https://huggingface.co/litert-community/VibeThinker-3B/resolve/${model.revision}/model.litertlm", model.url)
    assertEquals(4_000_000_000, model.storageBytes)

    val text = Json.encodeToString(HubModel.serializer(), model)
    assertFalse("derived values are not stored", text.contains("\"url\""))
    assertEquals(model, Json.decodeFromString(HubModel.serializer(), text))
  }
}
