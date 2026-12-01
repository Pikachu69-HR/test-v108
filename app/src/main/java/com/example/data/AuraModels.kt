package com.example.data

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.example.R
import com.example.ui.theme.AuraMintAccent
import com.example.ui.theme.AuraMintSoft
import com.example.ui.theme.AuraSakuraAccent
import com.example.ui.theme.AuraSakuraSoft
import com.example.ui.theme.AuraSkyAccent
import com.example.ui.theme.AuraSkySoft

enum class AuraCharacter(
    val id: Int,
    val title: String,
    val subtitle: String,
    val styleTag: String,
    @DrawableRes val avatarRes: Int,
    val accentColor: Color,
    val softSurfaceColor: Color,
    val overlayBgArgb: Int,
    val overlayAccentArgb: Int
) {
    SAKURA(
        id = 1,
        title = "Aura Sakura",
        subtitle = "Clay Cat-Ear Headphones",
        styleTag = "Choice 1 • Warm Rose",
        avatarRes = R.drawable.img_aura_char_1,
        accentColor = AuraSakuraAccent,
        softSurfaceColor = AuraSakuraSoft,
        overlayBgArgb = 0xF5FFF1F6.toInt(),
        overlayAccentArgb = 0xFFFF6E9F.toInt()
    ),
    SKY(
        id = 2,
        title = "Aura Sky",
        subtitle = "Starlight Pastel Hoodie",
        styleTag = "Choice 2 • Periwinkle",
        avatarRes = R.drawable.img_aura_char_2,
        accentColor = AuraSkyAccent,
        softSurfaceColor = AuraSkySoft,
        overlayBgArgb = 0xF5EEF4FF.toInt(),
        overlayAccentArgb = 0xFF5D8BFF.toInt()
    ),
    MINT(
        id = 3,
        title = "Aura Mint",
        subtitle = "Blossom Cozy Sweater",
        styleTag = "Choice 3 • Mint Cream",
        avatarRes = R.drawable.img_aura_char_3,
        accentColor = AuraMintAccent,
        softSurfaceColor = AuraMintSoft,
        overlayBgArgb = 0xF5ECFCF6.toInt(),
        overlayAccentArgb = 0xFF32C492.toInt()
    );

    companion object {
        fun fromId(id: Int): AuraCharacter = entries.firstOrNull { it.id == id } ?: SAKURA
    }
}

enum class BrainLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val speechLocaleTag: String
) {
    BILINGUAL(
        code = "bn-en",
        displayName = "Bangla + English",
        nativeLabel = "বাংলা + English",
        speechLocaleTag = "bn-BD"
    ),
    ENGLISH(
        code = "en-US",
        displayName = "English Only",
        nativeLabel = "English",
        speechLocaleTag = "en-US"
    ),
    BANGLA(
        code = "bn-BD",
        displayName = "Bangla Only",
        nativeLabel = "বাংলা (Bangla)",
        speechLocaleTag = "bn-BD"
    );

    companion object {
        fun fromCode(code: String?): BrainLanguage =
            entries.firstOrNull { it.code == code } ?: BILINGUAL
    }
}

enum class AssistantMode(val labelEn: String, val labelBn: String) {
    SLEEP("Sleeping", "ঘুমাচ্ছে"),
    AWAKE("Alive & Listening", "শুনছে"),
    COMPOSING("Drafting Message", "মেসেজ লিখছে"),
    READY_TO_SEND("Ready to Send", "পাঠাতে প্রস্তুত")
}

data class ControlledAppInfo(
    val packageName: String,
    val displayName: String,
    val voiceAlias: String = displayName.lowercase(),
    val isImportedApk: Boolean = false,
    val requirePhonePassword: Boolean = false,
    val isInstalledOnDevice: Boolean = true
)

data class BrainLogEntry(
    val id: Long,
    val timestampMs: Long,
    val spokenText: String,
    val detectedLanguage: String,
    val intentLabel: String,
    val responseText: String,
    val confidence: Float,
    val ownerVerified: Boolean,
    val resultingMode: AssistantMode
)

data class AuraConfig(
    val wakeName: String = "aura",
    val selectedCharacter: AuraCharacter = AuraCharacter.SAKURA,
    val brainLanguage: BrainLanguage = BrainLanguage.BILINGUAL,
    val controlledApps: List<ControlledAppInfo> = emptyList(),
    val voiceprint: FloatArray? = null,
    val voiceprintThreshold: Float = 0.72f,
    val requireOwnerVoice: Boolean = true,
    val requirePhonePasswordForSecurity: Boolean = true,
    val appPinHash: String? = null,
    val showOverlayWhileSleeping: Boolean = false,
    val autoStartService: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AuraConfig) return false
        return wakeName == other.wakeName &&
            selectedCharacter == other.selectedCharacter &&
            brainLanguage == other.brainLanguage &&
            controlledApps == other.controlledApps &&
            (voiceprint contentEquals other.voiceprint) &&
            voiceprintThreshold == other.voiceprintThreshold &&
            requireOwnerVoice == other.requireOwnerVoice &&
            requirePhonePasswordForSecurity == other.requirePhonePasswordForSecurity &&
            appPinHash == other.appPinHash &&
            showOverlayWhileSleeping == other.showOverlayWhileSleeping &&
            autoStartService == other.autoStartService
    }

    override fun hashCode(): Int {
        var result = wakeName.hashCode()
        result = 31 * result + selectedCharacter.hashCode()
        result = 31 * result + brainLanguage.hashCode()
        result = 31 * result + controlledApps.hashCode()
        result = 31 * result + (voiceprint?.contentHashCode() ?: 0)
        result = 31 * result + voiceprintThreshold.hashCode()
        result = 31 * result + requireOwnerVoice.hashCode()
        result = 31 * result + requirePhonePasswordForSecurity.hashCode()
        result = 31 * result + (appPinHash?.hashCode() ?: 0)
        result = 31 * result + showOverlayWhileSleeping.hashCode()
        result = 31 * result + autoStartService.hashCode()
        return result
    }
}
