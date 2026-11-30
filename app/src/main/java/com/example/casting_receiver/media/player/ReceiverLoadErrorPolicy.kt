package com.example.casting_receiver.media.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy


@OptIn(UnstableApi::class)
class ReceiverLoadErrorPolicy(minRetryCount: Int) : DefaultLoadErrorHandlingPolicy(minRetryCount) {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = loadErrorInfo.exception
        if (e is HttpDataSource.InvalidResponseCodeException && isPermanent(e.responseCode)) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    companion object {
        fun isPermanent(code: Int): Boolean = code in 400..499 && code != 408 && code != 429
    }
}
