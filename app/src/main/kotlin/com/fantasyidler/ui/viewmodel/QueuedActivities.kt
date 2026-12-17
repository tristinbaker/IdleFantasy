package com.fantasyidler.ui.viewmodel

import com.fantasyidler.data.model.PlayerFlags
import com.fantasyidler.data.model.SkillSession

/**
 * How many times each activity is queued or running, keyed "skill:activityKey", so activity
 * rows can show a queued marker (discussion #1568). Only entries for the side the player is
 * on (mainland or Elder Isle) count.
 */
data class QueuedActivities(val byActivity: Map<String, Int> = emptyMap()) {
    fun count(skill: String, activityKey: String): Int = byActivity["$skill:$activityKey"] ?: 0

    fun countForSkill(skill: String): Int =
        byActivity.entries.sumOf { (key, n) -> if (key.substringBefore(':') == skill) n else 0 }

    companion object {
        fun from(flags: PlayerFlags, activeSession: SkillSession?): QueuedActivities {
            val counts = mutableMapOf<String, Int>()
            fun add(skill: String, key: String) { counts.merge("$skill:$key", 1, Int::plus) }
            activeSession
                ?.takeIf { !it.completed && it.workerSlot == 0 && it.isElderSession == flags.onElderIsle }
                ?.let { add(it.skillName, it.activityKey) }
            flags.sessionQueue
                .filter { it.isElderSession == flags.onElderIsle }
                .forEach { add(it.skillName, it.activityKey) }
            return QueuedActivities(counts)
        }
    }
}
