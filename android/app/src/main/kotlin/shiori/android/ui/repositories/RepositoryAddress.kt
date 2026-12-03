package shiori.android.ui.repositories

import java.net.URI

sealed interface RepositoryAddress {
    data class Good(val url: String) : RepositoryAddress
    data class Bad(val reason: String) : RepositoryAddress
}

/** A typed or pasted address. The engine decides whether a repository is there. */
fun checkRepositoryAddress(typed: String): RepositoryAddress {
    val text = typed.trim()
    if (text.isEmpty()) return RepositoryAddress.Bad("Enter the repository’s address.")
    val notAnAddress = RepositoryAddress.Bad("This doesn’t look like a web address.")
    val uri = try {
        URI(if ("://" in text) text else "https://$text")
    } catch (_: Exception) {
        return notAnAddress
    }
    return when {
        !uri.scheme.equals("https", ignoreCase = true) -> RepositoryAddress.Bad("The address has to start with https://")
        uri.rawUserInfo != null -> RepositoryAddress.Bad("Remove the name and password from the address.")
        uri.host.isNullOrEmpty() || '.' !in uri.host -> notAnAddress
        else -> RepositoryAddress.Good(uri.toString())
    }
}
