package shiori.android.sources

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Answers requests from a map of address to content; everything else is a 404. */
internal class FakeWeb {
    val files = mutableMapOf<String, ByteArray>()
    val requested = mutableListOf<String>()

    val fetcher = HttpsFetcher(
        OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            synchronized(requested) { requested += url }
            val body = files[url]
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200).message("x").body((body ?: ByteArray(0)).toResponseBody()).build()
        }.build(),
    )
}
