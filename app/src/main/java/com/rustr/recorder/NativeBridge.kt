package com.rustr.recorder

object NativeBridge {
    init { System.loadLibrary("rustr_core") }

    external fun engineVersion(): String
    external fun validateRecordingConfig(width: Int, height: Int, fps: Int, bitrate: Int): Boolean
}
