package app.aaps.di.metro

import app.aaps.ui.activities.ErrorActivity
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * The `:ui` entry points Android constructs must have a member injector entry.
 *
 * Same reason as [ReceiverInjectorsTest]: a missing entry is not a build error. Android builds the
 * class, the lookup by runtime class finds nothing, and `injectMetroMembers` throws.
 */
class UiMemberInjectorsTest {

    private val injectors get() = testRoot().contributedMemberInjectors

    @Test
    fun `the ui activities have injectors`() {
        assertThat(injectors.keys).contains(ErrorActivity::class)
    }
}
