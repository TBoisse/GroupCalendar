package fr.creafriendly.groupcalendar

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import fr.creafriendly.groupcalendar.data.ApiJson
import fr.creafriendly.groupcalendar.data.Group
import fr.creafriendly.groupcalendar.data.InvitePreview
import fr.creafriendly.groupcalendar.data.Member
import fr.creafriendly.groupcalendar.data.Occurrence
import fr.creafriendly.groupcalendar.data.SavedRange
import fr.creafriendly.groupcalendar.data.Validation
import fr.creafriendly.groupcalendar.data.mergeRanges
import fr.creafriendly.groupcalendar.ui.ItemForm
import fr.creafriendly.groupcalendar.ui.groupsNeedingAdmin
import fr.creafriendly.groupcalendar.ui.inviteToken
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class LogicTest {
    // Shapes produced by backend/app/api.py (group_json, item_json)
    private val groupJson = """{"id":1,"name":"Famille","description":"","auto_list":true,"edit_policy":"creator",
        "invite_url":"http://127.0.0.1:8000/join/abc","members":[{"id":3,"email":"a@b.c","first_name":"Ann","photo_url":null,
        "language":"fr","nickname":"Nana","display_name":"Nana"}],"categories":[{"id":2,"name":"Sport","color":"#ff0000"}]}"""

    private fun occ(id: Int, start: String, end: String = start, title: String = "t$id") = """{"id":$id,"kind":"list","title":"$title",
        "description":"- a\n- b","all_day":true,"start":"${start}T00:00:00","end":"${end}T00:00:00","series_start":"${start}T00:00:00",
        "series_end":"${end}T00:00:00","recurrence":"none","monthly_mode":"date","recurrence_until":null,"category_id":null,
        "color":"#94B4EB","creator_id":3,"people":[3],"done":false,"checked":[1],"can_edit":false,"can_check":true}"""

    private fun parse(vararg json: String) = ApiJson.decodeFromString<List<Occurrence>>("[" + json.joinToString(",") + "]")

    @Test
    fun decodesServerJson() {
        val g = ApiJson.decodeFromString<Group>(groupJson)
        assertEquals("creator", g.editPolicy)
        assertEquals("Nana", g.members[0].displayName)
        assertNull(g.members[0].photoUrl)
        val o = parse(occ(5, "2026-12-07")).single()
        assertEquals(listOf(1), o.checked)
        assertEquals(false, o.canEdit)
        assertEquals(LocalDate.of(2026, 12, 7), o.startDay)
    }

    @Test
    fun encodesItemBodyInSnakeCase() {
        val body = ItemForm.create(null, LocalDate.of(2026, 12, 7), 14).also { it.title = " Foot " }.body()
        val json = ApiJson.parseToJsonElement(ApiJson.encodeToString(body)).jsonObject
        assertEquals("event", json["kind"].toString().trim('"'))
        assertEquals("false", json["all_day"].toString())
        assertEquals("\"2026-12-07T14:00\"", json["start"].toString())
        assertEquals("\"2026-12-07T15:00\"", json["end"].toString())
        assertEquals("null", json["category_id"].toString())
        assertEquals("null", json["occurrence"].toString())
        assertEquals("\"Foot\"", json["title"].toString())
    }

    @Test
    fun listLinesGetTheMarker() {
        val f = ItemForm.create(null, LocalDate.now(), null)
        f.changeKind("list")
        f.changeDescription(TextFieldValue("a", TextRange(1)), false)
        assertEquals(TextFieldValue("- a", TextRange(3)), f.description)
        f.changeDescription(TextFieldValue("- a\n", TextRange(4)), false)
        assertEquals(TextFieldValue("- a\n- ", TextRange(6)), f.description)
        f.changeDescription(TextFieldValue("- a\n- b", TextRange(7)), false)
        // deleting the marker joins the line to the one above
        f.changeDescription(TextFieldValue("- a\n b", TextRange(4)), false)
        assertEquals("- a b", f.description.text)
    }

    @Test
    fun autoListContinuesAndEnds() {
        val f = ItemForm.create(null, LocalDate.now(), null)
        f.description = TextFieldValue("* x", TextRange(3))
        f.changeDescription(TextFieldValue("* x\n", TextRange(4)), true)
        assertEquals(TextFieldValue("* x\n* ", TextRange(6)), f.description)
        f.changeDescription(TextFieldValue("* x\n* \n", TextRange(7)), true)
        assertEquals(TextFieldValue("* x\n", TextRange(4)), f.description)
        f.changeDescription(TextFieldValue("* x\n\n", TextRange(5)), false)
        assertEquals("* x\n\n", f.description.text)
    }

    @Test
    fun recycleDropsCheckedLines() {
        val item = parse(occ(5, "2020-01-01")).single().copy(description = "- a\n- b\n- c", checked = listOf(1))
        val f = ItemForm.create(item, item.startDay, null)
        f.recycle()
        assertEquals("- a\n- c", f.description.text)
        assertNull(f.editing)
        assertEquals(LocalDate.now(), f.startDate)
    }

    @Test
    fun offlineRangesNewerWins() {
        val old = SavedRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), parse(occ(1, "2026-12-07"), occ(2, "2026-12-20")))
        // newer week view: item 1 was deleted, item 3 added
        val newer = SavedRange(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13), parse(occ(3, "2026-12-08")))
        val result = mergeRanges(listOf(old, newer), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        assertEquals(listOf(3, 2), result.map { it.id })
        assertEquals(listOf(3), mergeRanges(listOf(old, newer), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13)).map { it.id })
    }

    @Test
    fun inviteTokenFromLinkOrToken() {
        assertEquals("abc", inviteToken(" https://gc.creafriendly.fr/join/abc "))
        assertEquals("abc", inviteToken("abc"))
    }

    @Test
    fun reminderTimes() {
        val list = parse(occ(1, "2026-12-08")).single()
        // 20:00 the day before for anything without a time
        assertEquals(LocalDateTime.of(2026, 12, 7, 20, 0), reminderTime(list, 3))
        assertEquals(LocalDateTime.of(2026, 12, 7, 20, 0), reminderTime(list.copy(kind = "event"), 3))
        // 30 minutes before an event with a time
        val event = list.copy(kind = "event", allDay = false, start = "2026-12-08T00:10:00")
        assertEquals(LocalDateTime.of(2026, 12, 7, 23, 40), reminderTime(event, 3))
        // not a participant, or a task already done: nothing
        assertNull(reminderTime(list, 4))
        assertEquals(LocalDateTime.of(2026, 12, 7, 20, 0), reminderTime(list.copy(people = emptyList()), 4))
        assertNull(reminderTime(list.copy(kind = "task", done = true), 3))
        // hidden comes from the server
        assertEquals(false, list.hidden)
    }

    @Test
    fun doneRules() {
        val now = LocalDateTime.parse("2026-12-08T12:00:00")
        val list = parse(occ(1, "2026-12-08")).single()
        assertEquals(false, list.isDone(now))
        assertEquals(true, list.copy(checked = listOf(0, 1)).isDone(now))
        assertEquals(false, list.copy(description = "", checked = emptyList()).isDone(now))
        val event = list.copy(kind = "event")
        assertEquals(false, event.isDone(now))
        assertEquals(true, event.copy(end = "2026-12-07T00:00:00").isDone(now))
        val timed = event.copy(allDay = false, start = "2026-12-08T10:00:00", end = "2026-12-08T11:00:00")
        assertEquals(true, timed.isDone(now))
        assertEquals(false, timed.copy(end = "2026-12-08T13:00:00").isDone(now))
        assertEquals(true, list.copy(kind = "task", done = true).isDone(now))
    }

    // Same cases as the server's email check (backend/app/auth.py)
    @Test
    fun emailValidation() {
        listOf("a@b.fr", "prenom.nom+tag@gmail.com", "x_y@sous.domaine.co.uk", "élodie@exemple.fr", "a@münchen.de", "a@my-site.io", "  a@b.fr  ")
            .forEach { assertTrue(it, Validation.emailValid(it)) }
        listOf("notanemail", "a@b", "@b.fr", "a@.fr", "a@b.", "a b@c.fr", "a@b c.fr", "a@@b.fr", "a@-b.fr", "a@b-.fr", "a@b.c", "a@b.123", "<a>@b.fr", "x".repeat(65) + "@b.fr")
            .forEach { assertFalse(it, Validation.emailValid(it)) }
    }

    @Test
    fun passwordRules() {
        assertEquals(listOf(false, true, true), Validation.passwordRules("abc12!"))
        assertEquals(listOf(true, false, true), Validation.passwordRules("abcdefgh!"))
        assertEquals(listOf(true, true, false), Validation.passwordRules("abcdefg1"))
        assertEquals(listOf(true, true, false), Validation.passwordRules("abcdef1 é")) // a space or a letter is not special
        assertTrue(Validation.passwordStrong("abcdef1!"))
    }

    @Test
    fun invitePreview() {
        val p = ApiJson.decodeFromString<InvitePreview>("""{"id":4,"name":"Famille","description":"","member_count":3,"is_member":false}""")
        assertEquals(InvitePreview(4, "Famille", "", 3, false), p)
    }

    @Test
    fun memberAdminFlag() {
        val g = ApiJson.decodeFromString<Group>(groupJson.replace("\"display_name\":\"Nana\"", "\"display_name\":\"Nana\",\"is_admin\":true"))
        assertTrue(g.members.single().isAdmin)
        assertFalse(ApiJson.decodeFromString<Group>(groupJson).members.single().isAdmin)  // older servers: not admin
    }

    @Test
    fun groupsNeedingAdminOnAccountDeletion() {
        fun m(id: Int, admin: Boolean) = Member(id, "$id@x.fr", isAdmin = admin)
        val groups = listOf(
            Group(1, "only admin, others", members = listOf(m(1, true), m(2, false))),
            Group(2, "alone", members = listOf(m(1, true))),
            Group(3, "two admins", members = listOf(m(1, true), m(2, true))),
            Group(4, "not admin", members = listOf(m(1, false), m(2, true))),
        )
        assertEquals(listOf(1), groupsNeedingAdmin(groups, 1).map { it.id })
    }
}
