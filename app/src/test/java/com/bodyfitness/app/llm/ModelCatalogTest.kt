package com.bodyfitness.app.llm

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

  /** The catalog that actually ships in the app. */
  private val shipped: List<CatalogModel> = ModelCatalog.parse(File("src/main/assets/models.json").readText())

  @Test
  fun `the shipped catalog is well formed`() {
    assertTrue(shipped.isNotEmpty())
    for (model in shipped) {
      assertTrue("${model.id}: https only", model.url.startsWith("https://"))
      assertTrue("${model.id}: url ends with the file name", model.url.endsWith("/" + model.fileName))
      assertTrue("${model.id}: model file extension", model.fileName.endsWith(ModelStore.MODEL_SUFFIX))
      assertTrue("${model.id}: sha256 is 64 hex characters", Regex("[0-9a-f]{64}").matches(model.sha256))
      assertTrue("${model.id}: size", model.sizeBytes > 100_000_000)
      assertTrue("${model.id}: memory tier", model.minRamGb in 1..24)
      // A branch name can be re-pointed at a different file; a commit hash cannot.
      assertTrue("${model.id}: url is pinned to a commit", Regex("/resolve/[0-9a-f]{40}/").containsMatchIn(model.url))
    }
  }

  @Test
  fun `duplicate ids are rejected`() {
    val entry = """{"id":"a","name":"A","summary":"","url":"https://x/a.litertlm","fileName":"a.litertlm","sizeBytes":1,"sha256":"00","license":"MIT","minRamGb":1,"toolProfile":"LITE"}"""
    assertThrows(IllegalArgumentException::class.java) { ModelCatalog.parse("""{"version":1,"models":[$entry,$entry]}""") }
  }

  @Test
  fun `unknown fields from a newer catalog are ignored`() {
    val text = """{"version":2,"models":[{"id":"a","name":"A","summary":"","url":"https://x/a.litertlm","fileName":"a.litertlm","sizeBytes":1,"sha256":"00","license":"MIT","minRamGb":1,"toolProfile":"NONE","futureField":true}]}"""
    assertEquals("a", ModelCatalog.parse(text).single().id)
  }
}

class DeviceTierTest {

  private val shipped: List<CatalogModel> = ModelCatalog.parse(File("src/main/assets/models.json").readText())

  private fun gib(value: Double) = (value * 1024 * 1024 * 1024).toLong()

  @Test
  fun `reported memory is rounded up to the size the phone is sold as`() {
    assertEquals(4, DeviceTier.nominalRamGb(gib(3.6)))
    assertEquals(6, DeviceTier.nominalRamGb(gib(5.5)))
    assertEquals(8, DeviceTier.nominalRamGb(gib(7.4)))
    assertEquals(12, DeviceTier.nominalRamGb(gib(11.2)))
    assertEquals(1, DeviceTier.nominalRamGb(0))
  }

  @Test
  fun `each memory tier gets the most capable model it can hold`() {
    assertNull(DeviceTier.recommend(shipped, gib(1.8)))
    assertEquals("qwen3-0.6b", DeviceTier.recommend(shipped, gib(2.8))?.id)
    assertEquals("qwen3-0.6b", DeviceTier.recommend(shipped, gib(3.7))?.id)
    assertEquals("gemma-4-e2b", DeviceTier.recommend(shipped, gib(5.5))?.id)
    assertEquals("gemma-4-e2b", DeviceTier.recommend(shipped, gib(7.4))?.id)
    assertEquals("gemma-4-e4b", DeviceTier.recommend(shipped, gib(11.3))?.id)
    assertEquals("gemma-4-e4b", DeviceTier.recommend(shipped, gib(15.2))?.id)
  }

  @Test
  fun `small phones get a smaller context, never more than the model supports`() {
    assertEquals(2048, DeviceTier.contextTokens(gib(2.8), modelMax = 4096))
    assertEquals(2048, DeviceTier.contextTokens(gib(3.7), modelMax = 4096))
    assertEquals(4096, DeviceTier.contextTokens(gib(5.5), modelMax = 4096))
    assertEquals(4096, DeviceTier.contextTokens(gib(11.3), modelMax = 8192))
    assertEquals(1280, DeviceTier.contextTokens(gib(7.4), modelMax = 1280))
    assertEquals(1280, DeviceTier.contextTokens(gib(3.7), modelMax = 1280))
    assertEquals(2048, DeviceTier.contextTokens(gib(3.7), modelMax = null))
    assertEquals(4096, DeviceTier.contextTokens(gib(7.4), modelMax = null))
  }

  @Test
  fun `models above the device tier are flagged`() {
    val e2b = shipped.first { it.id == "gemma-4-e2b" }
    assertTrue(DeviceTier.isTooHeavy(e2b, gib(3.7)))
    assertFalse(DeviceTier.isTooHeavy(e2b, gib(5.5)))
  }
}
