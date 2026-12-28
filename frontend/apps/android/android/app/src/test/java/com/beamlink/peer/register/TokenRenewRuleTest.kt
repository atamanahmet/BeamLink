package com.beamlink.peer.register

import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenRenewRuleTest {

    private val day = 24L * 60 * 60

    @Test
    fun longTokenIsDueSevenDaysBeforeExpiry() {
        val token = token(0, 30 * day)

        assertFalse(TokenRenewRule.isDue(token, (23 * day - 1) * 1000))
        assertTrue(TokenRenewRule.isDue(token, 23 * day * 1000))
    }

    @Test
    fun shortTokenIsDueAtHalfLife() {
        val token = token(0, 2 * day)

        assertFalse(TokenRenewRule.isDue(token, (day - 1) * 1000))
        assertTrue(TokenRenewRule.isDue(token, day * 1000))
    }

    @Test
    fun unreadableTokenIsDue() {
        assertTrue(TokenRenewRule.isDue("", 0))
        assertTrue(TokenRenewRule.isDue("a.%%%.c", 0))
        assertTrue(TokenRenewRule.isDue("a.e30.c", 0))
    }

    private fun token(issued: Long, expires: Long): String {
        val payload = """{"iat":$issued,"exp":$expires}"""
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray())
        return "header.$encoded.signature"
    }
}
