package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.CloudAccess
import com.sadashiv.cricscore.domain.DemoLogin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

internal object DemoMode {
    fun create(): DemoLogin = LocalDemoLogin()
}

internal class LocalDemoLogin : DemoLogin {
    private val session = MutableStateFlow(CloudAccess())
    override val access = session.asStateFlow()

    override fun signIn(email: String, password: String) {
        // This public verifier is only for the local debug demo, not production authentication.
        val verifier = MessageDigest.getInstance("SHA-256").digest(password.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        require(email.trim().equals("saddybirajdar@gmail.com", ignoreCase = true) &&
            verifier == "e75691a72c87cc1426c4254aee9b02ff585b80894fe159178001e43a2c8c2ba0") {
            "Invalid demo email or password."
        }
        session.value = CloudAccess(email = "saddybirajdar@gmail.com", approved = true, admin = true)
    }

    override fun signOut() { session.value = CloudAccess() }
}
