package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.SignInService
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import io.reactivex.Observable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccountRepositoryTest {
    private val core = Core()

    @Test
    fun signInIsSeenEvenIfTheCoreTellsNobody() = test { accounts ->
        assertNull(accounts.state.filterNotNull().first().selected)

        assertEquals(listOf("CODE"), accounts.signIn().toList())

        assertEquals("Name", accounts.state.value?.selected?.name)
    }

    @Test
    fun changeInTheCoreIsSeen() = test { accounts ->
        accounts.state.filterNotNull().first()

        core.signed += Person
        core.listener?.onAccountChanged(Person)

        assertEquals("Name", accounts.state.value?.selected?.name)
    }

    @Test
    fun ownCommentsAreThoseWithItsHandle() {
        fun by(author: String?) = Comment("1", "text", author, null, null, null, null, null)
        val account = UserAccount(1, "Name", null, null, true, Person, handle = "@Me")
        assertEquals(true, account.hasWritten(by("@me")))
        assertEquals(false, account.hasWritten(by("@me2")))
        assertEquals(false, account.hasWritten(by(null)))
        assertEquals("it isn't known", false, account.copy(handle = null).hasWritten(by(null)))
    }

    private fun test(block: suspend (AccountRepository) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined + Job())
        try {
            block(AccountRepository(core, scope))
        } finally {
            scope.cancel()
        }
    }

    private object Person : Account {
        override fun getId() = 1
        override fun getName() = "Name"
        override fun getEmail() = null
        override fun getAvatarImageUrl() = null
        override fun isSelected() = true
        override fun isEmpty() = false
    }

    private class Core : SignInService {
        val signed = mutableListOf<Account>()
        var listener: SignInService.OnAccountChange? = null

        override fun isSigned() = signed.isNotEmpty()
        override fun getAccounts() = signed
        override fun getSelectedAccount() = signed.firstOrNull()
        override fun addOnAccountChange(listener: SignInService.OnAccountChange) {
            this.listener = listener
        }
        override fun selectAccount(account: Account?) = Unit
        override fun removeAccount(account: Account?) = Unit
        override fun printDebugInfo() = ""
        override fun signInObserve(): Observable<String> = Observable.create {
            it.onNext("CODE")
            signed += Person
            it.onComplete()
        }
    }
}
