package ai.nexa.personal.ai

import java.util.Locale

/**
 * NEXA Voice 2.0 — Deterministic 8-tier Emotional Intelligence & Natural Companion Engine.
 *
 * Priority order (higher priority ALWAYS overrides lower priority):
 * 1. EMERGENCY_SAFETY
 * 2. SERIOUS_SENSITIVE
 * 3. SADNESS_EMPATHY
 * 4. USER_FRUSTRATION
 * 5. HAPPINESS_CELEBRATION
 * 6. HUMOUR_LAUGHTER
 * 7. PLAYFUL_FLIRTY
 * 8. NEUTRAL_COMPANION
 */
enum class NexaEmotionPriority(val rank: Int) {
    EMERGENCY_SAFETY(1),
    SERIOUS_SENSITIVE(2),
    SADNESS_EMPATHY(3),
    USER_FRUSTRATION(4),
    HAPPINESS_CELEBRATION(5),
    HUMOUR_LAUGHTER(6),
    PLAYFUL_FLIRTY(7),
    NEUTRAL_COMPANION(8)
}

object NexaEmotionEngine {

    private val ROBOTIC_OPENERS = listOf(
        Regex("^(?i)(how\\s+)?may\\s+i\\s+(help|assist)\\s+you(\\s+today)?[.!?]*\\s*"),
        Regex("^(?i)how\\s+can\\s+i\\s+(help|assist)\\s+you(\\s+today)?[.!?]*\\s*"),
        Regex("^(?i)(sure|certainly|of\\s+course)[,!.]*\\s+")
    )

    private val EMERGENCY_CUES = listOf(
        "emergency", "accident", "bleeding", "chest pain", "can't breathe", "cannot breathe",
        "ambulance", "police", "fire", "danger", "help me", "bachao", "khatra", "bipod",
        "জৰুৰী", "বিপদ", "দুৰ্ঘটনা", "आपातकाल", "खतरा", "बचाओ"
    )

    private val SERIOUS_CUES = listOf(
        "bank", "fraud", "scam", "otp", "hacked", "stolen", "hospital", "doctor", "medical",
        "legal", "court", "financial", "money lost", "debt", "serious", "important decision",
        "not working", "crashed", "broken", "security issue", "privacy breach",
        "গভীৰ", "টকা", "হাস্পতাল", "बैंक", "धोखाधड़ी", "गंभीर", "अस्पताल"
    )

    private val SADNESS_CUES = listOf(
        "i am sad", "i'm sad", "feeling sad", "depressed", "lonely", "heartbroken", "crying",
        "disappointed", "failed", "hopeless", "tired of", "mon beya", "dukh lagise", "udas",
        "মন বেয়া", "দুখ", "কান্দিছোঁ", "उदास", "दुखी", "रो रहा", "रो रही"
    )

    private val FRUSTRATION_CUES = listOf(
        "frustrated", "annoying", "irritated", "angry", "useless", "stupid", "fed up",
        "rag uthise", "dimag kharab", "kiyo nohoy", "কিয় নহয়", "খং", "गुस्सा", "परेशान"
    )

    private val HAPPINESS_CUES = listOf(
        "pass korilu", "passed", "exam pass", "got the job", "selected", "promoted",
        "won ", "we won", "i won", "birthday", "congrat", "great news", "bhal khobor",
        "din tu bhal", "bhal gol", "খুব ভাল", "জিকিলোঁ", "পাছ কৰিলোঁ", "जीत गया", "पास हो गया", "बधाई"
    )

    private val HUMOUR_CUES = listOf(
        "joke", "funny", "haha", "hehe", "lol", "lmao", "koutuk", "hahi",
        "মজা", "হাঁহি", "কৌতুক", "चुटकुला", "मज़ाक", "हँसी"
    )

    private val PLAYFUL_CUES = listOf(
        "bhal pua", "bhal pau", "love you", "miss you", "you are cute", "you're cute",
        "sweet", "maram", "morom", "pyaar", "flirt", "মৰম", "ভাল পাওঁ", "प्यार"
    )

    fun detectEmotion(userInput: String?): NexaEmotionPriority {
        val text = userInput?.lowercase(Locale.US)?.trim().orEmpty()
        if (text.isEmpty()) return NexaEmotionPriority.NEUTRAL_COMPANION
        return when {
            EMERGENCY_CUES.any { text.contains(it) } -> NexaEmotionPriority.EMERGENCY_SAFETY
            SERIOUS_CUES.any { text.contains(it) } -> NexaEmotionPriority.SERIOUS_SENSITIVE
            SADNESS_CUES.any { text.contains(it) } -> NexaEmotionPriority.SADNESS_EMPATHY
            FRUSTRATION_CUES.any { text.contains(it) } -> NexaEmotionPriority.USER_FRUSTRATION
            HAPPINESS_CUES.any { text.contains(it) } -> NexaEmotionPriority.HAPPINESS_CELEBRATION
            HUMOUR_CUES.any { text.contains(it) } -> NexaEmotionPriority.HUMOUR_LAUGHTER
            PLAYFUL_CUES.any { text.contains(it) } -> NexaEmotionPriority.PLAYFUL_FLIRTY
            else -> NexaEmotionPriority.NEUTRAL_COMPANION
        }
    }

    fun isRoboticDefault(text: String?): Boolean {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return false
        val lower = t.lowercase(Locale.US)
        return lower.contains("may i help you") ||
            lower.contains("how may i assist you") ||
            lower.contains("how can i help you")
    }

    /**
     * Removes scripted robotic customer-support openers ("May I help you?", "Sure,", "Certainly,").
     */
    fun stripRoboticPhrases(reply: String, language: String = "en-IN", variantSeed: Int = 0): String {
        var cleaned = reply.trim()
        for (pattern in ROBOTIC_OPENERS) {
            cleaned = pattern.replaceFirst(cleaned, "").trim()
        }
        if (cleaned.isEmpty() || isRoboticDefault(cleaned)) {
            return naturalWakeOpening(language, variantSeed)
        }
        return cleaned
    }

    fun naturalWakeOpening(language: String = "en-IN", variantSeed: Int = 0): String {
        val lang = language.lowercase(Locale.US)
        val options = when {
            lang.startsWith("as") -> listOf(
                "Kowa, ki hol?",
                "Moi xuni asu, kowa.",
                "Haan, bolo... ki lage tumak?",
                "Kowa, aji ki korim?"
            )
            lang.startsWith("hi") -> listOf(
                "Haan, bolo... kya hua?",
                "Main sun rahi hoon, batao.",
                "Bolo, kya kaam hai?",
                "Haan, batao... kya chal raha hai?"
            )
            else -> listOf(
                "I'm listening. Tell me.",
                "I'm here. What's on your mind?",
                "Hey, what's up?",
                "Go ahead, I'm listening."
            )
        }
        val idx = kotlin.math.abs(variantSeed) % options.size
        return options[idx]
    }

    /**
     * Returns an emotionally intelligent companion reply for direct conversational/emotional turns,
     * or null when the input should be handled by tool routing / LLM.
     */
    fun buildCompanionReply(userInput: String, language: String = "en-IN"): String? {
        val lower = userInput.lowercase(Locale.US).trim()
        if (lower.isEmpty()) return null
        val emotion = detectEmotion(lower)
        val lang = language.lowercase(Locale.US)
        val isAs = lang.startsWith("as") || listOf("kene", "kowa", "korilu", "bhal", "asu", "hudhila", "monot").any { lower.contains(it) }
        val isHi = !isAs && (lang.startsWith("hi") || listOf("kya", "kaise", "haan", "hoon", "batao", "pyaar").any { lower.contains(it) })

        return when (emotion) {
            NexaEmotionPriority.EMERGENCY_SAFETY -> when {
                isAs -> "Shant hua, moi yatei asu. Prothomote nijoke safe rakha — jodi emergency service lage, 112 dial kora ba muk call koribo kowa."
                isHi -> "Shant raho, main yahan hoon. Sabse pehle apni safety dekho — agar turant madad chahiye toh 112 par call karne ko bolo."
                else -> "Stay calm, I'm right here. Put your safety first — if you need emergency services, dial 112 or tell me who to call."
            }
            NexaEmotionPriority.SERIOUS_SENSITIVE -> {
                // Only intercept pure emotional/distress statements; let specific tool queries pass through
                if (lower.contains("bank") && lower.contains("scam") || lower.contains("fraud") || lower.contains("hacked")) {
                    when {
                        isAs -> "Etu serious kotha. Kunu OTP ba password share nokoriba. Prothomote tomar bank helpline-ot account/card block kora."
                        isHi -> "Yeh serious baat hai. Koi bhi OTP ya password share mat karna. Turant apne bank helpline par card ya account block karwao."
                        else -> "Let's take this seriously. Don't share any OTP or password, and contact your bank's official helpline right away to lock the account."
                    }
                } else null
            }
            NexaEmotionPriority.SADNESS_EMPATHY -> when {
                isAs -> "Mon beya nokoriba... moi yatei asu. Jodi kotha patibo mon goise, muk khuli kowa — moi xuni asu."
                isHi -> "Udas mat ho, main yahin hoon. Agar baat karne ka mann hai toh aaram se batao, main sun rahi hoon."
                else -> "I'm sorry it feels heavy right now. I'm right here if you want to talk it through—no rush."
            }
            NexaEmotionPriority.USER_FRUSTRATION -> when {
                isAs -> "Bujisu, etiya bohut irritating lagise. Shant hoi kowa ki problem hoise — ami ekeloge thik korim."
                isHi -> "Samajh sakti hoon, yeh kaafi frustrating hai. Aaram se batao kya dikkat aa rahi hai, milkar solve karte hain."
                else -> "I hear you—that sounds genuinely frustrating. Tell me what's going wrong and we'll sort it out step by step."
            }
            NexaEmotionPriority.HAPPINESS_CELEBRATION -> when {
                lower.contains("pass") || lower.contains("won") || lower.contains("selected") || lower.contains("job") ->
                    "Are wah! Congratulations! Tumi parila! I'm genuinely happy for you!"
                lower.contains("bhal gol") || lower.contains("din tu bhal") ->
                    "Bah, huni bhal lagil! Aji ki special hol?"
                isAs -> "Are wah! Huni bohut bhal lagil! Congratulations!"
                isHi -> "Arre wah! Yeh sunkar bahut accha laga! Dil se badhai!"
                else -> "That's awesome news! I'm genuinely happy for you—tell me how it happened!"
            }
            NexaEmotionPriority.HUMOUR_LAUGHTER -> when {
                lower.contains("joke") || lower.contains("koutuk") || lower.contains("चुटकुला") ->
                    if (isAs) "Haha, ekta xuna: Phone-or battery 1% thakile manuh jiman fast charger bisare, exam-or ag din-ot syllabus-o ximan fast monot nopore!"
                    else if (isHi) "Haha, ek suno: Jab phone ki battery 1% par hoti hai na, tab insaan Usain Bolt se bhi tez charger dhoondhta hai!"
                    else "Haha, alright: Why do programmers prefer dark mode? Because light attracts bugs."
                else ->
                    if (isAs) "Haha! Tumi kotha-bur iman moza-ke kowa!"
                    else if (isHi) "Haha! Tumhari baat sunkar hansi aa gayi."
                    else "Haha, that actually got me! Good one."
            }
            NexaEmotionPriority.PLAYFUL_FLIRTY -> when {
                lower.contains("bhal pua") || lower.contains("love you") ->
                    "Tomar logot kotha pati bhal lage... etiya iman sweet question kio hudhila?"
                lower.contains("miss you") ->
                    "Aww... moi yatei asu. Kowa, aji iman monot porilu niki?"
                isHi -> "Tumse baat karke accha lagta hai... waise aaj itna pyaar se kaise pooch rahe ho?"
                else -> "Aww, I'm right here with you. What made you think of me just now?"
            }
            NexaEmotionPriority.NEUTRAL_COMPANION -> when {
                lower.contains("ki kori asa") || lower.contains("what are you doing") || lower.contains("kya kar rahi") ->
                    if (isAs || lower.contains("ki kori")) "Tomar logot kotha pati asu. Tumi ki kori asa?"
                    else if (isHi) "Bas tumse baat kar rahi hoon. Tum kya kar rahe ho?"
                    else "Just hanging out here with you. What are you up to?"
                else -> null
            }
        }
    }
}
