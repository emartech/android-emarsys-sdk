package com.emarsys.mobileengage.iam.model.requestRepositoryProxy

import com.emarsys.core.database.repository.Repository
import com.emarsys.core.database.repository.SqlSpecification
import com.emarsys.core.database.repository.specification.Everything
import com.emarsys.core.endpoint.ServiceEndpointProvider
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.provider.uuid.UUIDProvider
import com.emarsys.core.request.model.CompositeRequestModel
import com.emarsys.core.request.model.RequestMethod
import com.emarsys.core.request.model.RequestModel
import com.emarsys.core.request.model.specification.FilterByUrlPattern
import com.emarsys.mobileengage.iam.InAppEventHandlerInternal
import com.emarsys.mobileengage.iam.model.buttonclicked.ButtonClicked
import com.emarsys.mobileengage.iam.model.displayediam.DisplayedIam
import com.emarsys.mobileengage.util.RequestModelHelper
import io.kotest.matchers.shouldBe
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.util.concurrent.atomic.AtomicInteger

class RequestRepositoryProxyIdMatchingRegressionTest {
    private companion object {
        const val EVENT_HOST = "https://mobile-events.eservice.emarsys.net"
        const val OTHER_URL = "https://me-client.eservice.emarsys.net/v3/client"
        const val EVENTS = 200
    }

    private val equalsCalls = AtomicInteger()

    private inner class CountingRequestModel(url: String, id: String, payload: Map<String, Any?>) :
        RequestModel(url, RequestMethod.POST, payload, mapOf("header" to "value"), 1L, Long.MAX_VALUE, id) {
        override fun equals(other: Any?): Boolean {
            equalsCalls.incrementAndGet()
            return super.equals(other)
        }

        override fun hashCode(): Int = super.hashCode()
    }

    private lateinit var requestRepository: Repository<RequestModel, SqlSpecification>
    private lateinit var proxy: RequestRepositoryProxy

    @Before
    fun setUp() {
        requestRepository = mock()
        val iamRepository = mock<Repository<DisplayedIam, SqlSpecification>> {
            on { query(any()) } doReturn emptyList()
        }
        val buttonClickedRepository = mock<Repository<ButtonClicked, SqlSpecification>> {
            on { query(any()) } doReturn emptyList()
        }
        val timestampProvider = mock<TimestampProvider> { on { provideTimestamp() } doReturn 2L }
        val uuidProvider = mock<UUIDProvider> { on { provideId() } doReturn "composite-id" }
        val eventServiceProvider = mock<ServiceEndpointProvider> { on { provideEndpointHost() } doReturn EVENT_HOST }
        val requestModelHelper = mock<RequestModelHelper>()
        whenever(requestModelHelper.isCustomEvent(any())).thenAnswer {
            (it.arguments[0] as RequestModel).url.toString().startsWith(EVENT_HOST)
        }
        proxy = RequestRepositoryProxy(
            requestRepository,
            iamRepository,
            buttonClickedRepository,
            timestampProvider,
            uuidProvider,
            mock<InAppEventHandlerInternal>(),
            eventServiceProvider,
            requestModelHelper
        )
    }

    private fun event(index: Int) = CountingRequestModel(
        "$EVENT_HOST/v3/apps/code/client/events",
        "event-$index",
        mapOf("events" to listOf(mapOf("type" to "custom", "name" to "event$index", "attributes" to mapOf("key" to "value")))),
    )

    private fun other(id: String) = CountingRequestModel(OTHER_URL, id, mapOf("key" to "value"))

    private fun queryWithCustomEvents(): Pair<List<RequestModel>, List<RequestModel>> {
        val before = other("before")
        val after = other("after")
        val events = (0 until EVENTS).map { event(it) }
        val stored = listOf(before) + events + listOf(after)
        whenever(requestRepository.query(any())).thenAnswer {
            if (it.arguments[0] is FilterByUrlPattern) events else stored
        }
        equalsCalls.set(0)
        return proxy.query(Everything()) to events
    }

    @Test
    fun customEventsAreMatchedByIdWithoutComparingRequestPayloads() {
        queryWithCustomEvents()

        equalsCalls.get() shouldBe 0
    }

    @Test
    fun customEventsAreReplacedByOneCompositeAtTheFirstEventPosition() {
        val (result, events) = queryWithCustomEvents()

        result.map { it.id } shouldBe listOf("before", "composite-id", "after")
        (result[1] as CompositeRequestModel).originalRequestIds.toList() shouldBe events.map { it.id }
    }
}
