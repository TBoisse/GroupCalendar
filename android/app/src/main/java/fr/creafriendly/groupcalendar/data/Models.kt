package fr.creafriendly.groupcalendar.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime

// JSON keys are snake_case (see Repository.json naming strategy)

@Serializable
data class User(
    val id: Int,
    val email: String,
    val firstName: String = "",
    val photoUrl: String? = null,
    val language: String = "fr",
)

@Serializable
data class Member(
    val id: Int,
    val email: String,
    val firstName: String = "",
    val photoUrl: String? = null,
    val nickname: String? = null,
    val displayName: String = "",
    val isAdmin: Boolean = false,
)

/** GET /api/join/{token}: the invited group, before joining it. */
@Serializable
data class InvitePreview(
    val id: Int,
    val name: String,
    val description: String = "",
    val memberCount: Int = 0,
    val isMember: Boolean = false,
)

@Serializable
data class Category(val id: Int, val name: String, val color: String)

@Serializable
data class Group(
    val id: Int,
    val name: String,
    val description: String = "",
    val autoList: Boolean = true,
    val editPolicy: String = "all",
    val inviteUrl: String = "",
    val members: List<Member> = emptyList(),
    val categories: List<Category> = emptyList(),
)

@Serializable
data class Occurrence(
    val id: Int,
    val kind: String,
    val title: String,
    val description: String = "",
    val allDay: Boolean = true,
    val start: String,
    val end: String,
    val seriesStart: String,
    val seriesEnd: String,
    val recurrence: String = "none",
    val monthlyMode: String = "date",
    val recurrenceUntil: String? = null,
    val categoryId: Int? = null,
    val color: String = "#94B4EB",
    val creatorId: Int? = null,
    val people: List<Int> = emptyList(),
    val hidden: Boolean = false,
    val done: Boolean = false,
    val checked: List<Int> = emptyList(),
    val canEdit: Boolean = true,
    val canCheck: Boolean = false,
) {
    val startDt: LocalDateTime get() = LocalDateTime.parse(start)
    val endDt: LocalDateTime get() = LocalDateTime.parse(end)
    val startDay: LocalDate get() = LocalDate.parse(start.take(10))
    val endDay: LocalDate get() = LocalDate.parse(end.take(10))

    /** Done: a checked task, a list with every line checked, or an event already over (same rules as the web app). */
    fun isDone(now: LocalDateTime = LocalDateTime.now()): Boolean = when (kind) {
        "task" -> done
        "list" -> {
            val lines = description.split("\n").withIndex().filter { it.value.drop(1).trim().isNotEmpty() }
            lines.isNotEmpty() && lines.all { it.index in checked }
        }
        else -> if (allDay) endDay < now.toLocalDate() else endDt < now
    }
}

@Serializable
data class AuthResponse(val token: String, val user: User)

@Serializable
data class ItemBody(
    val kind: String,
    val title: String,
    val description: String,
    val allDay: Boolean,
    val start: String,
    val end: String,
    val categoryId: Int?,
    val recurrence: String,
    val monthlyMode: String,
    val people: List<Int>,
    val hidden: Boolean,
    val occurrence: String?,
)

@Serializable
data class CheckedResponse(val checked: List<Int>)
