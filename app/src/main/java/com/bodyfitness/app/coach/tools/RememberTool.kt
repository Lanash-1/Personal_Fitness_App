package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.CoachRepository
import com.bodyfitness.app.data.NotesFullException
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import javax.inject.Inject
import kotlin.math.ceil

/**
 * Keeps a lasting fact the user tells the coach about themselves ("my left knee hurts on
 * lunges"). Notes are part of every later conversation, so only the user's own words get in.
 */
class RememberTool @Inject constructor(private val journal: CoachRepository) : CoachTool {

  override val spec =
    ToolSpec(
      name = "remember",
      description =
        "Keep a lasting fact the user tells you about themselves, such as an injury, a food they avoid or when they can train, " +
          "so that it is known in later conversations. Not for questions or requests for advice.",
      parameters = listOf(ToolParam("note", ParamType.STRING, "The fact in one short sentence, in the user's own words")),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.FULL

  // "Remember that …" needs no model to be understood, so it works with the smallest one too.
  override val directForAnyModel = true
  override val label = "Making a note"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val note = tidy(args.string("note").orEmpty())
    if (note.split(' ').size < MIN_WORDS) return ToolOutcome.error("note is required: one short sentence about the user.")
    // A note nobody wanted is simply not made. One the user did want and did not get is a failure they should see.
    val unasked = args.heard?.let { !toldSomething(it.userMessage) } ?: false
    if ('?' in note) return ToolOutcome.error("Not saved: that is a question, not a fact about the user.", turnedDown = unasked)
    if (note.length > CoachRepository.MAX_NOTE_LENGTH) {
      return ToolOutcome.error(
        "Not saved: a note can be ${CoachRepository.MAX_NOTE_LENGTH} characters at most. Say it in one short sentence.",
        account = "I did not note that: it is too long to keep. Say it in a sentence or two.",
      )
    }
    args.heard?.let { heard ->
      if (!inTheirWords(note, heard.recent)) {
        return ToolOutcome.error(
          "Not saved: the user did not say that. Only keep what the user has told you about themselves, in their words.",
          turnedDown = unasked,
        )
      }
    }

    val known = journal.notes().map { it.id }.toSet()
    val saved =
      try {
        journal.addNote(note)
      } catch (full: NotesFullException) {
        return ToolOutcome.error(
          "Not saved: the coach's notes are full. The user can remove some under Settings, Coach notes.",
          account = "I could not note that: I am already keeping ${CoachRepository.MAX_NOTES} notes. Remove some under Settings → Coach notes first.",
        )
      }
    if (saved.id in known) {
      // Nothing new was written, so there is nothing to hand out a receipt for.
      return ToolOutcome(mapOf("saved" to true, "note" to saved.text, "already_known" to true), account = "I already have that noted: \"${saved.text}\".")
    }
    return ToolOutcome(
      mapOf("saved" to true, "note" to saved.text),
      account = "Noted. I will keep in mind: \"${saved.text}\". You can see and remove these notes under Settings → Coach notes.",
      receipt = saved.id.toString(),
    )
  }

  override suspend fun undo(receipt: String): UndoResult {
    val id = receipt.toLongOrNull() ?: return UndoResult(false, "That can no longer be undone.")
    return if (journal.deleteNote(id)) UndoResult(true, "Forgotten: that note is removed.") else UndoResult(false, "That note was already removed.")
  }

  /**
   * "Remember that my left knee hurts on lunges", "keep in mind: I train at home on weekends".
   * Not "remember to log my weight" (a reminder), nor anything asked as a question.
   */
  override suspend fun direct(said: String): Map<String, Any?>? {
    val text = said.trim().replace('’', '\'').replace(SPACES, " ")
    if ('?' in text) return null
    val match = REQUEST.matchEntire(text) ?: return null
    val rest = match.groupValues[2].trim()
    // Without "that" or a colon, only a sentence about themselves is clearly a fact to keep.
    if (match.groupValues[1].isEmpty() && !FIRST_PERSON.containsMatchIn(rest)) return null
    if (NOT_A_FACT.containsMatchIn(rest)) return null
    val note = tidy(rest)
    if (note.split(' ').size < MIN_WORDS || note.length > CoachRepository.MAX_NOTE_LENGTH) return null
    return mapOf("note" to note)
  }

  /** True if [message] states something about the user or asks for it to be kept, rather than only asking a question. */
  private fun toldSomething(message: String): Boolean {
    val text = message.trim().replace('’', '\'')
    if (KEEP_WORDS.containsMatchIn(text)) return true
    return '?' !in text && !ASKING.containsMatchIn(text) && ABOUT_THEMSELVES.containsMatchIn(text)
  }

  private fun tidy(raw: String): String =
    raw.replace(SPACES, " ").trim().trim('"', '\'', '“', '”').trim().trimEnd('.', '!').trim().replaceFirstChar { it.uppercase() }

  /** True if most of what [note] says is in [said]. A model may reword a little; it may not add a fact of its own. */
  private fun inTheirWords(note: String, said: String): Boolean {
    val theirs = words(said)
    val mine = words(note).filter { it !in FILLER }
    if (mine.isEmpty()) return false
    val found = mine.count { word -> theirs.any { same(it, word) } }
    return found >= ceil(mine.size * SHARE_IN_THEIR_WORDS).toInt()
  }

  private fun words(text: String): List<String> = text.lowercase().split(NOT_A_WORD).filter { it.length >= MIN_WORD }

  /** The same word, or two forms of it: "hurts" and "hurting". */
  private fun same(a: String, b: String): Boolean = a == b || (a.length >= STEM && b.length >= STEM && a.take(STEM) == b.take(STEM))

  private companion object {
    const val MIN_WORDS = 2
    const val MIN_WORD = 3
    const val STEM = 4
    const val SHARE_IN_THEIR_WORDS = 0.6
    val SPACES = Regex("\\s+")
    val NOT_A_WORD = Regex("[^a-z0-9]+")

    /** Group 1: a word that marks what follows as the thing to keep. Group 2: that thing. */
    val REQUEST =
      Regex(
        "(?:please |pls |can you |could you )?(?:please )?(?:remember|keep in mind|bear in mind|don't forget|do not forget|make a note)( that|:|,)? (.+)",
        RegexOption.IGNORE_CASE,
      )
    val FIRST_PERSON = Regex("^(?:i|i'm|im|i've|ive|i'd|i'll|my|we|our)\\b", RegexOption.IGNORE_CASE)
    val NOT_A_FACT = Regex("^(?:to|when|how|what|where|why|who|if|whether|time|me|it|this|that|of)\\b", RegexOption.IGNORE_CASE)

    val KEEP_WORDS = Regex("\\b(?:remember|keep in mind|bear in mind|don't forget|do not forget|note)\\b", RegexOption.IGNORE_CASE)
    val ASKING =
      Regex(
        "^(?:what|why|how|when|where|who|which|is|are|am|should|can|could|do|does|did|will|would|give|tell|show|explain|suggest|help)\\b",
        RegexOption.IGNORE_CASE,
      )
    val ABOUT_THEMSELVES = Regex("\\b(?:i|im|ive|my|we|our)\\b", RegexOption.IGNORE_CASE)

    /** Words a model adds when it retells a fact, which say nothing about whether the fact is the user's. */
    val FILLER =
      setOf(
        "user", "users", "the", "and", "for", "has", "have", "had", "that", "this", "with", "when", "are", "was", "were", "they", "their", "them",
        "she", "her", "his", "him", "you", "your", "does", "did", "doing", "during", "while", "from", "about", "will", "would", "should", "can",
        "could", "who", "whom", "which", "also", "very", "says", "said",
      )
  }
}
