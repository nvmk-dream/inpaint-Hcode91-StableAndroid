package com.hcode91.stableandroid

data class ExpandedDressPrompt(
    val prompt: String,
    val negative: String,
    val dressGuardActive: Boolean
)

object DressStylePhysics {
    private val antiCutSkirtTags = listOf(
        "cropped mini saree",
        "tailored short hem",
        "cut-off skirt seam",
        "stiff straight hem",
        "short mini skirt"
    )

    fun splitTags(text: String): List<String> =
        text.split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun isChipActive(promptText: String, chipTag: String): Boolean {
        val targets = splitTags(chipTag)
        if (targets.isEmpty()) return false
        val activeSet = splitTags(promptText).map { it.lowercase() }.toSet()
        return targets.all { it.lowercase() in activeSet }
    }

    fun toggleTag(promptText: String, chipTag: String): String {
        val targets = splitTags(chipTag)
        if (targets.isEmpty()) return promptText
        val parts = splitTags(promptText).toMutableList()
        val activeSet = parts.map { it.lowercase() }.toSet()
        if (targets.all { it.lowercase() in activeSet }) {
            val removeLower = targets.map { it.lowercase() }.toSet()
            parts.removeAll { it.lowercase() in removeLower }
        } else {
            for (t in targets) {
                if (parts.none { it.equals(t, ignoreCase = true) }) {
                    parts.add(t)
                }
            }
        }
        return parts.joinToString(", ")
    }

    fun mergeTags(existing: String, extraTags: List<String>): String {
        val parts = splitTags(existing).toMutableList()
        for (t in extraTags) {
            if (parts.none { it.equals(t, ignoreCase = true) }) {
                parts.add(t)
            }
        }
        return parts.joinToString(", ")
    }

    fun hasDressTuckCue(prompt: String): Boolean {
        val lower = prompt.lowercase()
        return prompt.contains("முட்டி") ||
            prompt.contains("சொருகி") ||
            prompt.contains("சொருக") ||
            prompt.contains("ஏற்றி") ||
            prompt.contains("மடித்து கட்டிய") ||
            lower.contains("tucked") ||
            lower.contains("pulled upward") ||
            lower.contains("hitched upward") ||
            lower.contains("unpleated")
    }

    fun expandDressStylePhysics(rawPrompt: String, rawNegative: String): ExpandedDressPrompt {
        var prompt = rawPrompt.trim()
        var negative = rawNegative.trim()
        val lower = prompt.lowercase()

        val hasNighty = lower.contains("nighty") ||
            lower.contains("nightgown") ||
            prompt.contains("நைட்டி")
        val hasPavadai = lower.contains("pavadai") ||
            lower.contains("skirt") ||
            prompt.contains("பாவாடை")
        val hasSaree = lower.contains("saree") ||
            lower.contains("sari") ||
            prompt.contains("புடவை") ||
            prompt.contains("சேலை")

        val hasTuckOrLift = hasDressTuckCue(prompt) ||
            lower.contains("tuck") ||
            lower.contains("knee")

        val hasFormalPleat = prompt.contains("நாகரிகமான") ||
            prompt.contains("முறையாக") ||
            prompt.contains("நேர்த்தியான") ||
            (lower.contains("pleated") && !lower.contains("unpleated"))

        var guardActive = false
        if (hasTuckOrLift) {
            guardActive = true
            val alreadyExpanded = lower.contains("twisted horizontal bunched") ||
                lower.contains("thick bunched wrinkled fabric folds") ||
                lower.contains("crinkled bunched pleats") ||
                lower.contains("never a cut short skirt")
            if (!alreadyExpanded) {
                val physics = when {
                    hasNighty -> "full-length nighty fabric lifted upward to knee level and tucked thickly into waist in dense gathered horizontal cloth creases and overhanging fabric fold, bare calves below knees, never a cut short skirt"
                    hasPavadai -> "long pavadai skirt hem hitched upward to knee level and gathered tightly tucked into waist with crinkled bunched pleats, bare lower legs below knees, never a cut short skirt"
                    else -> "full-length saree cloth pulled upward from ankle hem to knee level and tightly gathered and tucked into waistband in thick twisted horizontal bunched fabric rolls around waist and hip, diagonal folded fabric creases above knees, realistic bare calves below knees, heavy authentic cloth tension, never a cut short skirt"
                }
                prompt = if (prompt.isEmpty()) physics else "$prompt, $physics"
            }
            negative = mergeTags(negative, antiCutSkirtTags)
        } else if (hasFormalPleat && hasSaree && !lower.contains("crisp vertical center pleats")) {
            val formal = "traditional full floor-length saree draped modestly to ankles, crisp vertical center pleats, neatly pinned pallu and smooth unbroken hemline"
            prompt = if (prompt.isEmpty()) formal else "$prompt, $formal"
        }

        return ExpandedDressPrompt(prompt = prompt, negative = negative, dressGuardActive = guardActive)
    }

    fun expandVideoMotionDressPhysics(rawPrompt: String, rawNegative: String): ExpandedDressPrompt {
        var prompt = rawPrompt.trim()
        var negative = rawNegative.trim()
        val lower = prompt.lowercase()

        val mentionsTraditionalGarment = hasDressTuckCue(prompt) ||
            lower.contains("saree") ||
            lower.contains("sari") ||
            lower.contains("nighty") ||
            lower.contains("pavadai") ||
            lower.contains("fold") ||
            lower.contains("pleat") ||
            prompt.contains("புடவை") ||
            prompt.contains("நைட்டி") ||
            prompt.contains("பாவாடை") ||
            prompt.contains("மடிப்பு") ||
            prompt.contains("பிரி")

        var guardActive = false
        if (mentionsTraditionalGarment) {
            guardActive = true
            if (!lower.contains("natural tucked fabric folds")) {
                prompt = if (prompt.isEmpty()) {
                    "preserve natural tucked fabric folds and realistic cloth crease physics without cutting or shortening garment hem"
                } else {
                    "$prompt, preserve natural tucked fabric folds and realistic cloth crease physics without cutting or shortening garment hem"
                }
            }
            negative = mergeTags(negative, antiCutSkirtTags)
        }

        return ExpandedDressPrompt(prompt = prompt, negative = negative, dressGuardActive = guardActive)
    }
}
