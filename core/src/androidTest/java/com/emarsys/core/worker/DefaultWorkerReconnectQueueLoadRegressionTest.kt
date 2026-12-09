package com.emarsys.core.worker

import com.emarsys.core.CoreCompletionHandler
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.connection.ConnectionState
import com.emarsys.core.connection.ConnectionWatchDog
import com.emarsys.core.database.repository.Repository
import com.emarsys.core.database.repository.SqlSpecification
import com.emarsys.core.request.RestClient
import com.emarsys.core.request.factory.CompletionHandlerProxyProvider
import com.emarsys.core.request.model.RequestModel
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class DefaultWorkerReconnectQueueLoadRegressionTest {
    private lateinit var requestRepository: Repository<RequestModel, SqlSpecification>
    private lateinit var worker: DefaultWorker

    @Before
    fun setUp() {
        val watchDog = mock<ConnectionWatchDog>()
        whenever(watchDog.isConnected).thenReturn(true)
        requestRepository = mock()
        val proxyProvider = mock<CompletionHandlerProxyProvider>()
        whenever(proxyProvider.provideProxy(any(), any())).thenReturn(mock())
        worker = spy(
            DefaultWorker(
                requestRepository,
                watchDog,
                ConcurrentHandlerHolderFactory.create(),
                mock<CoreCompletionHandler>(),
                mock<RestClient>(),
                proxyProvider
            )
        )
        doNothing().`when`(worker).run()
    }

    @Test
    fun reconnect_mustNotLoadTheOfflineQueue_andStillStartsTheWorker() {
        worker.onConnectionChanged(ConnectionState.CONNECTED, true)

        verify(requestRepository, never()).query(any())
        verify(worker).run()
    }

    @Test
    fun reconnectOnMobileData_mustNotLoadTheOfflineQueue() {
        worker.onConnectionChanged(ConnectionState.CONNECTED_MOBILE_DATA, true)

        verify(requestRepository, never()).query(any())
        verify(worker).run()
    }

    @Test
    fun disconnect_neitherLoadsTheQueueNorStartsTheWorker() {
        worker.onConnectionChanged(ConnectionState.DISCONNECTED, false)

        verify(requestRepository, never()).query(any())
        verify(worker, never()).run()
    }
}
