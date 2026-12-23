package com.groove.music.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class AudioOutputDevice(
    val key: String = "speaker",
    val name: String = "Phone Speaker",
    val isExternal: Boolean = false,
)

@Singleton
class AudioDeviceMonitor @Inject constructor(
    @param:ApplicationContext context: Context,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val _currentDevice = MutableStateFlow(AudioOutputDevice())
    val currentDevice: StateFlow<AudioOutputDevice> = _currentDevice.asStateFlow()

    init {
        refreshActiveDevice()
        runCatching {
            audioManager?.registerAudioDeviceCallback(
                object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshActiveDevice()
                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshActiveDevice()
                },
                null,
            )
        }
    }

    fun refreshActiveDevice() {
        val manager = audioManager ?: return
        val outputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull().orEmpty()

        val bt = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    it.type == AudioDeviceInfo.TYPE_HEARING_AID)
        }
        val usb = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
        val wired = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        }

        val resolved = when {
            bt != null -> {
                val product = bt.productName?.toString()?.trim().orEmpty().ifBlank { "Bluetooth Audio" }
                AudioOutputDevice(
                    key = "bt_${product.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                    name = product,
                    isExternal = true,
                )
            }
            usb != null -> {
                val product = usb.productName?.toString()?.trim().orEmpty().ifBlank { "USB-C DAC" }
                AudioOutputDevice(
                    key = "usb_${product.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                    name = product,
                    isExternal = true,
                )
            }
            wired != null -> AudioOutputDevice(
                key = "wired_headset",
                name = "Wired Headphones",
                isExternal = true,
            )
            else -> AudioOutputDevice(
                key = "speaker",
                name = "Phone Speaker",
                isExternal = false,
            )
        }

        _currentDevice.value = resolved
    }
}
