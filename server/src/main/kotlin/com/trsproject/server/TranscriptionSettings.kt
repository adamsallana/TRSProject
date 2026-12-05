package com.trsproject.server

/**
 * Speech-to-text provider. Each engine carries the models we use with it, so picking an engine
 * always yields a compatible model. <Transcription> and <Gather> name models differently:
 * - [speechModel]: <Transcription speechModel>, paired with transcriptionEngine="[twilioName]".
 * - [gatherSpeechModel]: <Gather speechModel>. Deepgram models are "deepgram_nova-2{-model}" /
 *   "deepgram_nova-3{-model}"; an unsupported language + model combination makes the <Gather> fail.
 * - [gatherEnhanced]: <Gather enhanced="true"> only applies to Google's phone_call model.
 * Check Twilio's docs when changing models: support varies by engine and language.
 */
internal enum class TranscriptionEngine(
    val twilioName: String,
    val speechModel: String,
    val gatherSpeechModel: String,
    val gatherEnhanced: Boolean
) {
    GOOGLE("google", "telephony", "phone_call", gatherEnhanced = true),
    DEEPGRAM("deepgram", "nova-3", "deepgram_nova-3", gatherEnhanced = false);

    companion object {
        val DEFAULT = GOOGLE

        /** Unknown or missing names fall back to [DEFAULT], so user input never reaches TwiML verbatim. */
        fun fromName(name: String?): TranscriptionEngine =
            entries.firstOrNull { it.twilioName.equals(name?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Per-call captioning options chosen by the app user. They travel to Twilio in the TwiML webhook
 * URL's query string (see [toQuery]), so the server keeps no per-call state for them.
 */
internal data class TranscriptionSettings(
    val engine: TranscriptionEngine = TranscriptionEngine.DEFAULT,
    /** Send interim (still-changing) text while someone is speaking, not just final text. */
    val partialResults: Boolean = true
) {
    /** Query string (no leading '?') for the /api/twiml webhook. */
    fun toQuery(): String = "$ENGINE_PARAM=${engine.twilioName}&$PARTIAL_PARAM=$partialResults"

    /** "?<query>" escaped for use inside TwiML (XML needs '&' written as "&amp;"). */
    fun toTwimlQuery(): String = "?" + toQuery().replace("&", "&amp;")

    companion object {
        const val ENGINE_PARAM = "engine"
        const val PARTIAL_PARAM = "partial"

        fun from(engine: String?, partialResults: String?): TranscriptionSettings =
            TranscriptionSettings(
                engine = TranscriptionEngine.fromName(engine),
                partialResults = partialResults?.trim()?.lowercase()?.toBooleanStrictOrNull() ?: true
            )
    }
}
