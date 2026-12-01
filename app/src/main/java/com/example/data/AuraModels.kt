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
    val overlayBgRgb: Int,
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
        overlayBgRgb = 0xFFF1F6,
        overlayAccentArgb = 0xFFFF6E9F.toInt()
    ),
    SKY(
        id = 2,
        title = "Hinata Sky",
        subtitle = "Starlight Pastel Hoodie",
        styleTag = "Choice 2 • Hinata Lavender",
        avatarRes = R.drawable.img_aura_char_2,
        accentColor = AuraSkyAccent,
        softSurfaceColor = AuraSkySoft,
        overlayBgRgb = 0xEEF4FF,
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
        overlayBgRgb = 0xECFCF6,
        overlayAccentArgb = 0xFF32C492.toInt()
    );

    companion object {
        fun fromId(id: Int): AuraCharacter = entries.firstOrNull { it.id == id } ?: SAKURA
    }
}

enum class VoiceProfile(
    val id: String,
    val displayName: String,
    val description: String,
    val pitch: Float,
    val speechRate: Float
) {
    HINATA(
        id = "hinata",
        displayName = "Hinata (Naruto Anime Girl)",
        description = "Soft, polite & sweet gentle anime-girl voice",
        pitch = 1.34f,
        speechRate = 0.94f
    ),
    SAKURA(
        id = "sakura",
        displayName = "Sakura (Warm Sweet)",
        description = "Warm cheerful companion voice",
        pitch = 1.20f,
        speechRate = 0.98f
    ),
    CRYSTAL(
        id = "crystal",
        displayName = "Crystal (Clear AI)",
        description = "Crisp, bright, energetic assistant tone",
        pitch = 1.10f,
        speechRate = 1.04f
    );

    companion object {
        fun fromId(id: String?): VoiceProfile = entries.firstOrNull { it.id == id } ?: HINATA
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
        speechLocaleTag = "en-IN"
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
    val wakeName: String = "meo",
    val selectedCharacter: AuraCharacter = AuraCharacter.SKY,
    val voiceProfile: VoiceProfile = VoiceProfile.HINATA,
    val voiceReplyEnabled: Boolean = true,
    val brainLanguage: BrainLanguage = BrainLanguage.BILINGUAL,
    val controlledApps: List<ControlledAppInfo> = emptyList(),
    val voiceprint: FloatArray? = null,
    val voiceprintThreshold: Float = 0.72f,
    val requireOwnerVoice: Boolean = true,
    val requirePhonePasswordForSecurity: Boolean = true,
    val appPinHash: String? = null,
    val showOverlayWhileSleeping: Boolean = true,
    val overlayOpacity: Float = 0.76f,
    val overlayClickThrough: Boolean = false,
    val preferOfflineSpeechPack: Boolean = false,
    val autoStartService: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AuraConfig) return false
        return wakeName == other.wakeName &&
            selectedCharacter == other.selectedCharacter &&
            voiceProfile == other.voiceProfile &&
            voiceReplyEnabled == other.voiceReplyEnabled &&
            brainLanguage == other.brainLanguage &&
            controlledApps == other.controlledApps &&
            (voiceprint contentEquals other.voiceprint) &&
            voiceprintThreshold == other.voiceprintThreshold &&
            requireOwnerVoice == other.requireOwnerVoice &&
            requirePhonePasswordForSecurity == other.requirePhonePasswordForSecurity &&
            appPinHash == other.appPinHash &&
            showOverlayWhileSleeping == other.showOverlayWhileSleeping &&
            overlayOpacity == other.overlayOpacity &&
            overlayClickThrough == other.overlayClickThrough &&
            preferOfflineSpeechPack == other.preferOfflineSpeechPack &&
            autoStartService == other.autoStartService
    }

    override fun hashCode(): Int {
        var result = wakeName.hashCode()
        result = 31 * result + selectedCharacter.hashCode()
        result = 31 * result + voiceProfile.hashCode()
        result = 31 * result + voiceReplyEnabled.hashCode()
        result = 31 * result + brainLanguage.hashCode()
        result = 31 * result + controlledApps.hashCode()
        result = 31 * result + (voiceprint?.contentHashCode() ?: 0)
        result = 31 * result + voiceprintThreshold.hashCode()
        result = 31 * result + requireOwnerVoice.hashCode()
        result = 31 * result + requirePhonePasswordForSecurity.hashCode()
        result = 31 * result + (appPinHash?.hashCode() ?: 0)
        result = 31 * result + showOverlayWhileSleeping.hashCode()
        result = 31 * result + overlayOpacity.hashCode()
        result = 31 * result + overlayClickThrough.hashCode()
        result = 31 * result + preferOfflineSpeechPack.hashCode()
        result = 31 * result + autoStartService.hashCode()
        return result
    }
}
