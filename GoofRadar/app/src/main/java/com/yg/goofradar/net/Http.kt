package com.yg.goofradar.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, val body: String, val url: String) :
    IOException("HTTP $code @ $url")

/**
 * 统一 HTTP 层。所有请求都带手机 UA，便于命中平台的 H5 接口。
 * 直连/代理由系统决定，海外 IP 会被部分平台风控，见 README。
 */
object Http {

    const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val JSON_TYPE = "application/json; charset=utf-8"
    private const val FORM_TYPE = "application/x-www-form-urlencoded; charset=utf-8"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String = ""
    ): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        applyCommon(builder, headers, cookie)
        exec(builder.build())
    }

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        cookie: String = ""
    ): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply {
            form.forEach { (k, v) -> add(k, v) }
        }.build()
        val builder = Request.Builder().url(url).post(body)
        applyCommon(builder, headers, cookie)
        exec(builder.build())
    }

    suspend fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String = ""
    ): String = withContext(Dispatchers.IO) {
        val body = json.toRequestBody(JSON_TYPE.toMediaType())
        val builder = Request.Builder().url(url).post(body)
        applyCommon(builder, headers, cookie)
        exec(builder.build())
    }

    private fun applyCommon(
        builder: Request.Builder,
        headers: Map<String, String>,
        cookie: String
    ) {
        builder.header("User-Agent", headers["User-Agent"] ?: UA)
        builder.header("Accept", headers["Accept"] ?: "application/json, text/plain, */*")
        builder.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        headers.forEach { (k, v) ->
            if (k != "User-Agent" && k != "Accept") builder.header(k, v)
        }
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
    }

    private fun exec(request: Request): String {
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw HttpException(resp.code, text.take(400), request.url.toString())
            return text
        }
    }

    val formType: String get() = FORM_TYPE
}
