package app.letsdive.provider

import app.letsdive.core.provider.ChatJson
import app.letsdive.core.provider.ErrorClassifier
import app.letsdive.core.provider.JsonParser
import app.letsdive.core.provider.ProviderErrorKind
import app.letsdive.core.provider.ProviderFailure
import app.letsdive.core.security.BoundedRead
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Simple verified-REST adapters beyond chat (transcription, TTS,
 * embeddings, rerank, OCR). Each endpoint/auth/model below was verified
 * against official docs on 2026-12-19 (docs/PROVIDER_REGISTRY.md).
 * Same safety properties as the chat adapter: pinned HTTPS host, no
 * redirects with credentials, bounded reads/timeouts, key never
 * logged or echoed, failures classified. These are not wired into
 * ProviderService chat; the voice/memory surfaces call them with the
 * owner's saved key. A provider is never called without a key.
 */
sealed interface RestResult<out T> {
    data class Success<T>(val value: T) : RestResult<T>
    data class Failure(val failure: ProviderFailure) : RestResult<Nothing>
}

private object PinnedHttp {
    fun post(
        host: String,
        url: String,
        headers: Map<String, String>,
        contentType: String,
        body: ByteArray,
        maxResponseBytes: Long = 2_000_000,
    ): RestResult<ByteArray> {
        val parsed = runCatching { URL(url) }.getOrNull()
            ?: return fail(ProviderErrorKind.BLOCKED_LOCALLY, "Bad endpoint URL.")
        if (parsed.protocol != "https" || parsed.host != host) {
            return fail(
                ProviderErrorKind.BLOCKED_LOCALLY,
                "Endpoint host is not the pinned official host; refused locally.",
            )
        }
        var connection: HttpURLConnection? = null
        return try {
            connection = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", contentType)
                setRequestProperty("Accept", "application/json")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            if (status in 300..399) {
                return fail(
                    ProviderErrorKind.BAD_REQUEST,
                    "Provider attempted a redirect (HTTP $status); refused.",
                    status,
                )
            }
            if (status !in 200..299) {
                runCatching {
                    connection.errorStream?.use { BoundedRead.bytes(it, 65_536) }
                }
                return RestResult.Failure(
                    ErrorClassifier.fromHttpStatus(
                        status, connection.getHeaderField("Retry-After"),
                    ),
                )
            }
            val bytes = connection.inputStream.use {
                BoundedRead.bytes(it, maxResponseBytes)
            } ?: return fail(
                ProviderErrorKind.BAD_REQUEST,
                "Provider response too large; refused.", status,
            )
            RestResult.Success(bytes)
        } catch (e: IOException) {
            RestResult.Failure(ErrorClassifier.fromIo(e.message))
        } catch (e: Exception) {
            RestResult.Failure(ErrorClassifier.fromIo(e.message))
        } finally {
            connection?.disconnect()
        }
    }

    fun fail(kind: ProviderErrorKind, message: String, status: Int? = null) =
        RestResult.Failure(ProviderFailure(kind, message, status))

    fun json(bytes: ByteArray): Map<*, *>? = runCatching {
        JsonParser(String(bytes, Charsets.UTF_8)).parseValue() as? Map<*, *>
    }.getOrNull()

    fun malformed(what: String) = fail(
        ProviderErrorKind.MALFORMED_RESPONSE,
        "$what response could not be parsed.",
    )
}

private fun bearer(key: String) = mapOf("Authorization" to "Bearer $key")

/** Groq Whisper: POST multipart file+model (official speech-to-text docs). */
object GroqTranscriptionAdapter {
    const val MODEL = "whisper-large-v3-turbo"

    fun transcribe(
        audio: ByteArray, fileName: String, mimeType: String, apiKey: String,
    ): RestResult<String> {
        val boundary = "letsdive-${System.nanoTime()}"
        val head = (
            "--$boundary\r\nContent-Disposition: form-data; name=\"model\"" +
                "\r\n\r\n$MODEL\r\n" +
                "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; " +
                "filename=\"${fileName.replace("\"", "")}\"\r\n" +
                "Content-Type: $mimeType\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        return when (val r = PinnedHttp.post(
            host = "api.groq.com",
            url = "https://api.groq.com/openai/v1/audio/transcriptions",
            headers = bearer(apiKey),
            contentType = "multipart/form-data; boundary=$boundary",
            body = head + audio + tail,
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> {
                val text = PinnedHttp.json(r.value)?.get("text") as? String
                if (text == null) PinnedHttp.malformed("Groq transcription")
                else RestResult.Success(text)
            }
        }
    }
}

/** Deepgram Nova-3: raw audio body, Authorization: Token (official docs). */
object DeepgramTranscriptionAdapter {
    fun transcribe(
        audio: ByteArray, mimeType: String, apiKey: String,
    ): RestResult<String> = when (val r = PinnedHttp.post(
        host = "api.deepgram.com",
        url = "https://api.deepgram.com/v1/listen?model=nova-3&smart_format=true",
        headers = mapOf("Authorization" to "Token $apiKey"),
        contentType = mimeType,
        body = audio,
    )) {
        is RestResult.Failure -> r
        is RestResult.Success -> {
            val root = PinnedHttp.json(r.value)
            val channels = (root?.get("results") as? Map<*, *>)
                ?.get("channels") as? List<*>
            val alternatives = (channels?.firstOrNull() as? Map<*, *>)
                ?.get("alternatives") as? List<*>
            val text = (alternatives?.firstOrNull() as? Map<*, *>)
                ?.get("transcript") as? String
            if (text == null) PinnedHttp.malformed("Deepgram transcription")
            else RestResult.Success(text)
        }
    }
}

/** ElevenLabs TTS: voice_id in path, xi-api-key header (official docs). */
object ElevenLabsTtsAdapter {
    const val MODEL = "eleven_multilingual_v2"

    fun synthesize(
        text: String, voiceId: String, apiKey: String,
    ): RestResult<ByteArray> {
        val safeVoice = voiceId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        if (safeVoice.isEmpty() || safeVoice != voiceId) {
            return PinnedHttp.fail(
                ProviderErrorKind.BLOCKED_LOCALLY,
                "A valid ElevenLabs voice ID from your account is needed.",
            )
        }
        val body = "{\"text\":${ChatJson.quote(text)}," +
            "\"model_id\":${ChatJson.quote(MODEL)}}"
        return PinnedHttp.post(
            host = "api.elevenlabs.io",
            url = "https://api.elevenlabs.io/v1/text-to-speech/$safeVoice",
            headers = mapOf("xi-api-key" to apiKey),
            contentType = "application/json",
            body = body.toByteArray(Charsets.UTF_8),
            maxResponseBytes = 20_000_000,
        )
    }
}

/** OCR.space: base64Image form field, apikey header (official API page). */
object OcrSpaceAdapter {
    fun recognize(
        image: ByteArray, mimeType: String, apiKey: String,
        language: String = "eng",
    ): RestResult<String> {
        val base64 = Base64.getEncoder().encodeToString(image)
        val form = "base64Image=" + java.net.URLEncoder.encode(
            "data:$mimeType;base64,$base64", "UTF-8",
        ) + "&language=" + java.net.URLEncoder.encode(language, "UTF-8") +
            "&OCREngine=2&isOverlayRequired=false"
        return when (val r = PinnedHttp.post(
            host = "api.ocr.space",
            url = "https://api.ocr.space/parse/image",
            headers = mapOf("apikey" to apiKey),
            contentType = "application/x-www-form-urlencoded",
            body = form.toByteArray(Charsets.UTF_8),
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> {
                val root = PinnedHttp.json(r.value)
                if (root?.get("IsErroredOnProcessing") == true) {
                    PinnedHttp.fail(
                        ProviderErrorKind.BAD_REQUEST,
                        "OCR.space could not read that image.",
                    )
                } else {
                    val results = root?.get("ParsedResults") as? List<*>
                    val text = results.orEmpty().joinToString("\n") {
                        (it as? Map<*, *>)?.get("ParsedText") as? String ?: ""
                    }.trim()
                    if (results == null) PinnedHttp.malformed("OCR.space")
                    else RestResult.Success(text)
                }
            }
        }
    }
}

private fun embeddingsBody(model: String, texts: List<String>): String =
    "{\"model\":${ChatJson.quote(model)},\"input\":[" +
        texts.joinToString(",") { ChatJson.quote(it) } + "]}"

private fun parseEmbeddings(bytes: ByteArray): RestResult<List<FloatArray>> {
    val data = PinnedHttp.json(bytes)?.get("data") as? List<*>
        ?: return PinnedHttp.malformed("Embeddings")
    val vectors = data.map { item ->
        val values = (item as? Map<*, *>)?.get("embedding") as? List<*>
            ?: return PinnedHttp.malformed("Embeddings")
        FloatArray(values.size) { (values[it] as? Number)?.toFloat() ?: 0f }
    }
    return RestResult.Success(vectors)
}

/** Jina embeddings + rerank (official API docs; Bearer key). */
object JinaAdapter {
    const val EMBED_MODEL = "jina-embeddings-v5-text-small"
    const val RERANK_MODEL = "jina-reranker-v3.5"

    fun embed(texts: List<String>, apiKey: String): RestResult<List<FloatArray>> =
        when (val r = PinnedHttp.post(
            host = "api.jina.ai", url = "https://api.jina.ai/v1/embeddings",
            headers = bearer(apiKey), contentType = "application/json",
            body = embeddingsBody(EMBED_MODEL, texts).toByteArray(Charsets.UTF_8),
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> parseEmbeddings(r.value)
        }

    /** Returns document indices best-first. */
    fun rerank(
        query: String, documents: List<String>, apiKey: String,
    ): RestResult<List<Int>> {
        val body = "{\"model\":${ChatJson.quote(RERANK_MODEL)}," +
            "\"query\":${ChatJson.quote(query)},\"documents\":[" +
            documents.joinToString(",") { ChatJson.quote(it) } + "]}"
        return when (val r = PinnedHttp.post(
            host = "api.jina.ai", url = "https://api.jina.ai/v1/rerank",
            headers = bearer(apiKey), contentType = "application/json",
            body = body.toByteArray(Charsets.UTF_8),
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> {
                val results = PinnedHttp.json(r.value)?.get("results") as? List<*>
                    ?: return PinnedHttp.malformed("Jina rerank")
                RestResult.Success(results.mapNotNull {
                    ((it as? Map<*, *>)?.get("index") as? Number)?.toInt()
                })
            }
        }
    }
}

/** Cohere Embed v2 + Rerank v2 (official docs; Bearer key, input_type). */
object CohereRetrievalAdapter {
    const val EMBED_MODEL = "embed-v4.0"
    const val RERANK_MODEL = "rerank-v3.5"

    fun embed(
        texts: List<String>, apiKey: String, isQuery: Boolean = false,
    ): RestResult<List<FloatArray>> {
        val body = "{\"model\":${ChatJson.quote(EMBED_MODEL)},\"texts\":[" +
            texts.joinToString(",") { ChatJson.quote(it) } +
            "],\"input_type\":\"${if (isQuery) "search_query" else "search_document"}\"," +
            "\"embedding_types\":[\"float\"]}"
        return when (val r = PinnedHttp.post(
            host = "api.cohere.com", url = "https://api.cohere.com/v2/embed",
            headers = bearer(apiKey), contentType = "application/json",
            body = body.toByteArray(Charsets.UTF_8),
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> {
                val embeddings = (PinnedHttp.json(r.value)
                    ?.get("embeddings") as? Map<*, *>)?.get("float") as? List<*>
                    ?: return PinnedHttp.malformed("Cohere embed")
                RestResult.Success(embeddings.map { vector ->
                    val values = vector as? List<*> ?: emptyList<Any>()
                    FloatArray(values.size) {
                        (values[it] as? Number)?.toFloat() ?: 0f
                    }
                })
            }
        }
    }

    /** Returns document indices best-first. */
    fun rerank(
        query: String, documents: List<String>, apiKey: String,
    ): RestResult<List<Int>> {
        val body = "{\"model\":${ChatJson.quote(RERANK_MODEL)}," +
            "\"query\":${ChatJson.quote(query)},\"documents\":[" +
            documents.joinToString(",") { ChatJson.quote(it) } + "]}"
        return when (val r = PinnedHttp.post(
            host = "api.cohere.com", url = "https://api.cohere.com/v2/rerank",
            headers = bearer(apiKey), contentType = "application/json",
            body = body.toByteArray(Charsets.UTF_8),
        )) {
            is RestResult.Failure -> r
            is RestResult.Success -> {
                val results = PinnedHttp.json(r.value)?.get("results") as? List<*>
                    ?: return PinnedHttp.malformed("Cohere rerank")
                RestResult.Success(results.mapNotNull {
                    ((it as? Map<*, *>)?.get("index") as? Number)?.toInt()
                })
            }
        }
    }
}
