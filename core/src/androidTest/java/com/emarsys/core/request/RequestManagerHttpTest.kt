package com.emarsys.core.request

import com.emarsys.core.Mapper
import com.emarsys.core.concurrency.ConcurrentHandlerHolderFactory
import com.emarsys.core.connection.ConnectionProvider
import com.emarsys.core.connection.ConnectionWatchDog
import com.emarsys.core.database.helper.CoreDbHelper
import com.emarsys.core.database.repository.Repository
import com.emarsys.core.database.repository.SqlSpecification
import com.emarsys.core.fake.FakeCompletionHandler
import com.emarsys.core.handler.ConcurrentHandlerHolder
import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.provider.uuid.UUIDProvider
import com.emarsys.core.request.factory.CoreCompletionHandlerMiddlewareProvider
import com.emarsys.core.request.model.RequestMethod
import com.emarsys.core.request.model.RequestModel
import com.emarsys.core.request.model.RequestModelRepository
import com.emarsys.core.shard.ShardModel
import com.emarsys.core.shard.ShardModelRepository
import com.emarsys.core.testUtil.HttpsMockServerRule
import com.emarsys.core.worker.DefaultWorker
import com.emarsys.core.worker.Worker
import com.emarsys.testUtil.DatabaseTestUtils.deleteCoreDatabase
import com.emarsys.testUtil.InstrumentationRegistry.Companion.getTargetContext
import io.kotest.matchers.shouldBe
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RequestManagerHttpTest {

    @Rule
    @JvmField
    val mockServer = HttpsMockServerRule()

    private lateinit var manager: RequestManager
    private lateinit var headers: MutableMap<String, String>
    private lateinit var model: RequestModel
    private lateinit var latch: CountDownLatch
    private lateinit var fakeCompletionHandler: FakeCompletionHandler
    private lateinit var concurrentHandlerHolder: ConcurrentHandlerHolder
    private lateinit var worker: Worker
    private lateinit var timestampProvider: TimestampProvider
    private lateinit var uuidProvider: UUIDProvider
    private lateinit var coreCompletionHandlerMiddlewareProvider: CoreCompletionHandlerMiddlewareProvider


    private lateinit var mockRequestModelMapper: Mapper<RequestModel, RequestModel>

    @Before
    fun init() {
        deleteCoreDatabase()
        val requestModelMappers: MutableList<Mapper<RequestModel, RequestModel>> = mutableListOf()
        mockRequestModelMapper = mock {
            on { map(any()) } doAnswer { invocation ->
                val args = invocation.arguments
                args[0] as RequestModel
            }
        }
        requestModelMappers.add(mockRequestModelMapper)
        val context = getTargetContext()
        concurrentHandlerHolder = ConcurrentHandlerHolderFactory.create()
        val connectionWatchDog: ConnectionWatchDog = mock {
            on { isConnected } doAnswer { true }
        }
        val coreDbHelper = CoreDbHelper(context, mutableMapOf())
        val requestRepository: Repository<RequestModel, SqlSpecification> =
            RequestModelRepository(coreDbHelper, concurrentHandlerHolder)
        val shardRepository: Repository<ShardModel, SqlSpecification> =
            ShardModelRepository(coreDbHelper, concurrentHandlerHolder)
        latch = CountDownLatch(1)
        fakeCompletionHandler = FakeCompletionHandler(latch)
        val restClient = RestClient(
            ConnectionProvider(),
            mock(),
            mock(),
            requestModelMappers.toList(),
            concurrentHandlerHolder
        )
        coreCompletionHandlerMiddlewareProvider = CoreCompletionHandlerMiddlewareProvider(
            requestRepository,
            concurrentHandlerHolder
        )
        worker = DefaultWorker(
            requestRepository,
            connectionWatchDog,
            concurrentHandlerHolder,
            fakeCompletionHandler,
            restClient,
            coreCompletionHandlerMiddlewareProvider
        )
        timestampProvider = TimestampProvider()
        uuidProvider = UUIDProvider()
        manager = RequestManager(
            concurrentHandlerHolder,
            requestRepository,
            shardRepository,
            worker as DefaultWorker,
            restClient,
            mock(),
            fakeCompletionHandler,
            mock(),
            mock()
        )
        headers = HashMap()
        headers["Accept"] = "application/json"
        headers["Content"] = "application/x-www-form-urlencoded"
        headers["Header1"] = "value1"
        headers["Header2"] = "value2"
    }

    @After
    fun tearDown() {
        concurrentHandlerHolder.coreLooper.quit()
    }

    @Test
    fun testGet() {
        submitAndAwait(RequestMethod.GET)

        assertRequest("GET").bodySize shouldBe 0
    }

    @Test
    fun testPost() {
        val payload = mapOf(
            "key1" to "val1",
            "key2" to "val2",
            "key3" to "val3",
            "key4" to 4,
            "deepKey" to mapOf("deep1" to "deepValue1", "deep2" to "deepValue2")
        )
        submitAndAwait(RequestMethod.POST, payload)

        val request = assertRequest("POST")
        val body = JSONObject(request.body!!.utf8())
        body["key1"] shouldBe "val1"
        body["key2"] shouldBe "val2"
        body["key3"] shouldBe "val3"
        body["key4"] shouldBe 4
        val soDeepJson = body.getJSONObject("deepKey")
        soDeepJson.getString("deep1") shouldBe "deepValue1"
        soDeepJson.getString("deep2") shouldBe "deepValue2"
    }

    @Test
    fun testPut() {
        submitAndAwait(RequestMethod.PUT)

        assertRequest("PUT").bodySize shouldBe 0
    }

    @Test
    fun testDelete() {
        submitAndAwait(RequestMethod.DELETE)

        assertRequest("DELETE").bodySize shouldBe 0
    }

    private fun submitAndAwait(method: RequestMethod, payload: Map<String, Any?>? = null) {
        mockServer.server.enqueue(MockResponse(code = 200))
        val builder = RequestModel.Builder(timestampProvider, uuidProvider).url(mockServer.url())
            .method(method).headers(headers)
        payload?.let { builder.payload(it) }
        model = builder.build()

        manager.submit(model, null)
        latch.await(10, TimeUnit.SECONDS) shouldBe true

        fakeCompletionHandler.exception shouldBe null
        fakeCompletionHandler.onErrorCount.toLong() shouldBe 0
        fakeCompletionHandler.onSuccessCount.toLong() shouldBe 1
        fakeCompletionHandler.successResponseModel!!.statusCode.toLong() shouldBe 200
    }

    private fun assertRequest(expectedMethod: String): RecordedRequest {
        val request = checkNotNull(mockServer.server.takeRequest(10, TimeUnit.SECONDS)) {
            "The mock server did not receive a request"
        }
        request.method shouldBe expectedMethod
        request.headers["Header1"] shouldBe "value1"
        request.headers["Header2"] shouldBe "value2"
        request.headers["Accept"] shouldBe "application/json"
        request.headers["Content"] shouldBe "application/x-www-form-urlencoded"
        return request
    }
}
