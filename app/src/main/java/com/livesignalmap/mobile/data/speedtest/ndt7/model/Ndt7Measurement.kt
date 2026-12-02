package com.livesignalmap.mobile.data.speedtest.ndt7.model

import com.google.gson.annotations.SerializedName

internal data class Ndt7Measurement(
    @SerializedName("AppInfo")
    val appInfo: Ndt7AppInfo?,

    @SerializedName("TCPInfo")
    val tcpInfo: Ndt7TcpInfo?
)

internal data class Ndt7AppInfo(
    @SerializedName("ElapsedTime")
    val elapsedTimeMicros: Long?,

    @SerializedName("NumBytes")
    val numBytes: Long?
)

internal data class Ndt7TcpInfo(
    @SerializedName("MinRTT")
    val minRttMicros: Long?,

    @SerializedName("RTT")
    val rttMicros: Long?,

    @SerializedName("BytesReceived")
    val bytesReceived: Long? = null,

    @SerializedName("ElapsedTime")
    val elapsedTimeMicros: Long? = null
)