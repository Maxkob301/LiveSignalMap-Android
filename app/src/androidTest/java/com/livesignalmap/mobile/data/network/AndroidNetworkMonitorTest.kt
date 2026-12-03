package com.livesignalmap.mobile.data.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.livesignalmap.mobile.domain.model.NetworkState
import com.livesignalmap.mobile.domain.model.NetworkTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidNetworkMonitorTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun createsMonitorAndPublishesInitialState() {
        AndroidNetworkMonitor(context).use { monitor ->

            val state = monitor.networkState.value

            assertTrue(state.revision > 0L)
            assertConsistentNetworkState(state)
        }
    }

    @Test
    fun returnsConsistentCurrentNetworkState() {
        AndroidNetworkMonitor(context).use { monitor ->

            val state = monitor.getCurrentState()

            assertConsistentNetworkState(state)
            assertEquals(0L, state.revision)
        }
    }

    @Test
    fun closePublishesUnknownState() {
        AndroidNetworkMonitor(context).use { monitor ->

            val previousRevision =
                monitor.networkState.value.revision

            monitor.close()

            val state = monitor.networkState.value

            assertEquals(
                NetworkState.UNKNOWN,
                state.copy(revision = 0L)
            )

            assertTrue(state.revision > previousRevision)
        }
    }

    @Test
    fun repeatedCloseDoesNotChangeState() {
        AndroidNetworkMonitor(context).use { monitor ->

            monitor.close()

            val closedState = monitor.networkState.value

            monitor.close()

            assertEquals(
                closedState,
                monitor.networkState.value
            )
        }
    }

    @Test
    fun synchronousSnapshotRemainsAvailableAfterClose() {
        AndroidNetworkMonitor(context).use { monitor ->

            monitor.close()

            val closedState = monitor.networkState.value

            val snapshot = monitor.getCurrentState()

            assertConsistentNetworkState(snapshot)
            assertEquals(0L, snapshot.revision)

            assertEquals(
                closedState,
                monitor.networkState.value
            )
        }
    }

    /**
     * Проверяет согласованность состояния сети независимо
     * от текущего подключения устройства.
     */
    private fun assertConsistentNetworkState(
        state: NetworkState
    ) {
        when (state.transport) {
            NetworkTransport.NONE -> {
                assertEquals(
                    NetworkState.DISCONNECTED,
                    state.copy(revision = 0L)
                )
            }

            NetworkTransport.UNKNOWN -> {
                if (state.networkId == null) {
                    assertEquals(
                        NetworkState.UNKNOWN,
                        state.copy(revision = 0L)
                    )
                } else {
                    assertEquals(
                        NetworkState(
                            networkId = state.networkId,
                            transport = NetworkTransport.UNKNOWN,
                            hasInternetCapability = false,
                            isValidated = false,
                            isVpnActive = false
                        ),
                        state.copy(revision = 0L)
                    )
                }
            }

            else -> {
                assertNotNull(state.networkId)
            }
        }
    }
}