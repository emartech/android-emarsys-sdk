package com.emarsys.core.testUtil

import com.emarsys.core.provider.timestamp.TimestampProvider
import com.emarsys.core.provider.uuid.UUIDProvider
import com.emarsys.core.request.model.RequestMethod
import com.emarsys.core.request.model.RequestMethod.GET
import com.emarsys.core.request.model.RequestModel

object RequestModelTestUtils {

    const val PLACEHOLDER_URL = "https://emarsys.test"

    @JvmStatic
    @JvmOverloads
    fun createRequestModel(
            method: RequestMethod = GET,
            url: String = PLACEHOLDER_URL): RequestModel =
            RequestModel.Builder(TimestampProvider(), UUIDProvider())
                    .url(url)
                    .method(method)
                    .headers(mapOf(
                            "accept" to "application/json",
                            "content" to "application/x-www-form-urlencoded"
                    ))
                    .build()

}
