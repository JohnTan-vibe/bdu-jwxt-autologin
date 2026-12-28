package com.jwxt.express.data

import java.util.UUID

/**
 * Credential and optional CSS selector configuration for a single authentication layer.
 *
 * [username] may be empty for password-only verification layers.
 */
data class PasswordGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val username: String = "",
    val password: String,
    val usernameSelector: String = "",
    val passwordSelector: String = "",
    val submitSelector: String = "",
)
