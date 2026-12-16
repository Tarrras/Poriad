package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SessionCodeTest {
    @Test fun signingInWithACode()=runTest {
        val tracked=mutableListOf<Pair<String,Map<String,String>>>()
        PoruchAnalytics.sink={ name,params -> tracked+=name to params }
        try {
            val auth=Auth(); auth.session.value=null
            val safety=Safety(AccountFacts())
            val app=testApp(Events(),backgroundScope,auth,safety=safety)
            runCurrent()
            app.sendSignInCode(" web@poriad.app "); runCurrent()
            assertEquals(listOf(" web@poriad.app "),auth.codesSent)
            assertEquals("web@poriad.app",app.state.value.session.awaitingCode)

            app.verifySignInCode("web@poriad.app","654321"); runCurrent()
            assertEquals(AppNotice.Failed(AppError.InvalidCode),app.state.value.notice)
            assertFalse(app.state.value.signedIn)
            assertEquals("web@poriad.app",app.state.value.session.awaitingCode,"the code step stays")

            app.verifySignInCode("web@poriad.app","123456"); runCurrent()
            assertEquals("code-user",app.state.value.session.userId)
            assertNull(app.state.value.session.awaitingCode)
            assertFalse(app.state.value.session.askBirthDate,"a new account's age comes from the consent line, quietly")
            assertEquals(1,safety.adultConfirmations)
            assertTrue(app.state.value.library.account.ageDeclared)
            assertFalse(app.state.value.needsAgeDeclaration)
            assertNotEquals(AppNotice.Told(AppMessage.AGE_CONFIRMED),app.state.value.notice,"no «age confirmed» toast")
            assertNotEquals(AppNotice.Told(AppMessage.SIGNED_IN),app.state.value.notice,"the sign-in sheet shows «Готово» itself, no toast")
            assertEquals("code",tracked.single { it.first=="login" }.second["method"])

            app.confirmAdult(); runCurrent()
            assertEquals(AppNotice.Told(AppMessage.AGE_CONFIRMED),app.state.value.notice)
            app.close()
        } finally { PoruchAnalytics.sink=null }
    }

    @Test fun aCodeAccountDeletesWithACode()=runTest {
        val auth=Auth(); auth.session.value=null
        val app=testApp(Events(),backgroundScope,auth,safety=Safety(AccountFacts(adultConfirmedAt="2026-11-01T10:00:00Z")),
            profiles=Profiles().apply { mine=mine.copy(userId="code-user",email="web@poriad.app") })
        runCurrent(); app.verifySignInCode("web@poriad.app","123456"); advanceTimeBy(1000); runCurrent()
        assertTrue(app.state.value.session.viaCode)
        assertTrue(app.state.value.session.passwordless,"no password field")

        app.sendDeletionCode(); runCurrent()
        assertEquals("web@poriad.app",auth.codesSent.single())
        app.deleteAccountWithCode("000000"); runCurrent()
        assertFalse(auth.deleted)
        assertTrue(app.state.value.signedIn)
        assertEquals(AppNotice.Failed(AppError.InvalidCode),app.state.value.notice)

        app.deleteAccountWithCode("123456"); runCurrent()
        assertNull(auth.deletedWithPassword)
        assertTrue(auth.deleted)
        assertFalse(app.state.value.signedIn)
        assertEquals(AppNotice.Told(AppMessage.ACCOUNT_DELETED),app.state.value.notice)
        app.close()
    }

    @Test fun aPasswordSessionStillAsksForThePassword() {
        assertFalse(SessionState(userId="u",providers=setOf("email"),methods=setOf("password")).passwordless)
        assertTrue(SessionState(userId="u",providers=setOf("google"),methods=setOf("oauth")).passwordless)
    }

    @Test fun closingTheScreenForgetsTheCode()=runTest {
        val auth=Auth(); auth.session.value=null
        val app=testApp(Events(),backgroundScope,auth)
        runCurrent(); app.sendSignInCode("a@b.co"); runCurrent()
        app.dismissConfirmationStep()
        assertNull(app.state.value.session.awaitingCode)
        app.close()
    }
}
