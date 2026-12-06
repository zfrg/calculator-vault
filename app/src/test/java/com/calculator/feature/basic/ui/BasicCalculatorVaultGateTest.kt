package com.calculator.feature.basic.ui

import com.calculator.R
import com.calculator.testing.FakeVaultRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Verifies the `=` PIN gate that hides the vault behind the calculator.
 *
 * The gate hashes on [Dispatchers.Default], which the test scheduler
 * does not drive, so each assertion waits for the state it expects
 * instead of calling `advanceUntilIdle()`. The unlock signal is a
 * one-shot [kotlinx.coroutines.flow.SharedFlow], so those tests
 * subscribe before pressing `=` or the event would be lost.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BasicCalculatorVaultGateTest {
    private val dispatcher = StandardTestDispatcher()
    private val vault = FakeVaultRepository()
    private lateinit var viewModel: BasicCalculatorViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = basicCalculatorViewModel(vaultRepository = vault)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun type(text: String) = viewModel.onEvent(BasicCalculatorEvent.Append(text))

    private fun pressEquals() = viewModel.onEvent(BasicCalculatorEvent.Equals)

    @Test
    fun `first setup asks for confirmation then reports success`() =
        runTest(dispatcher) {
            type("1234")
            pressEquals()
            viewModel.state.first { it.vaultHint == R.string.vault_pin_confirm }
            assertFalse(vault.isPinSet())

            // The confirm step must be the same digits typed again.
            type("1234")
            pressEquals()
            viewModel.state.first { it.vaultHint == R.string.vault_pin_set }

            assertTrue(vault.isPinSet())
            assertTrue(vault.verifyPin("1234"))
        }

    @Test
    fun `mismatched confirmation reports the error and stores no PIN`() =
        runTest(dispatcher) {
            type("1234")
            pressEquals()
            viewModel.state.first { it.vaultHint == R.string.vault_pin_confirm }

            type("4321")
            pressEquals()
            viewModel.state.first { it.vaultHint == R.string.vault_pin_mismatch }

            assertFalse(vault.isPinSet())
        }

    @Test
    fun `matching PIN unlocks the vault`() =
        runTest(dispatcher) {
            vault.setPin("1234")
            val unlocked = async(start = CoroutineStart.UNDISPATCHED) { viewModel.vaultUnlocked.first() }

            type("1234")
            pressEquals()
            unlocked.await()

            // The PIN must not linger on the display after unlocking.
            assertEquals("", viewModel.state.value.expression)
            assertNull(viewModel.state.value.vaultHint)
        }

    @Test
    fun `wrong PIN is evaluated like a normal number and never unlocks`() =
        runTest(dispatcher) {
            vault.setPin("1234")
            var unlocked = false
            // Subscribe synchronously so an unexpected unlock would be
            // caught; the flow never completes on its own, so the
            // collector is cancelled once the assertions are done.
            val collector = async(start = CoroutineStart.UNDISPATCHED) {
                viewModel.vaultUnlocked.collect { unlocked = true }
            }

            type("9999")
            pressEquals()
            viewModel.state.first { it.expression == "9999" }

            assertFalse(unlocked)
            assertNull(viewModel.state.value.vaultHint)
            collector.cancel()
        }

    @Test
    fun `non-digit expression is evaluated normally even when a PIN is set`() =
        runTest(dispatcher) {
            vault.setPin("1234")

            type("1+2")
            pressEquals()

            assertEquals("3", viewModel.state.value.expression)
        }

    @Test
    fun `a three digit number is too short to be a PIN`() =
        runTest(dispatcher) {
            vault.setPin("1234")

            type("123")
            pressEquals()

            assertEquals("123", viewModel.state.value.expression)
        }

    @Test
    fun `any key after a hint clears the message`() =
        runTest(dispatcher) {
            type("1234")
            pressEquals()
            viewModel.state.first { it.vaultHint == R.string.vault_pin_confirm }

            type("5")

            assertNull(viewModel.state.value.vaultHint)
        }
}
