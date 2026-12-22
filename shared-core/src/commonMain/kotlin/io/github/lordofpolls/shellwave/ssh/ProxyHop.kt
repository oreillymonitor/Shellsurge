package io.github.lordofpolls.shellwave.ssh

/** In dial order, farthest from the target first. A bastion authenticates like any other host. */
data class ProxyHop(
    val hostname: String,
    val port: Int,
    val username: String,
    val authMethod: AuthMethod
)
