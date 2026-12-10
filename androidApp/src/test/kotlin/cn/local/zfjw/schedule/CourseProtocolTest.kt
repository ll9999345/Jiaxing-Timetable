package cn.local.zfjw.schedule

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class CourseProtocolTest {
    private class School : CourseWire {
        var capped = false
        var taken = 12
        var selected = ""
        var teacher = "张老师"
        var token = "ticket"
        var round = "1"
        var pair = false
        var companionTaken = 1
        var guard = "1"
        var reply = "1"
        var accept = ""
        var saved = mutableListOf<Map<String, String>>()
        val rules = mutableMapOf("xh_id" to "student", "iskxk" to "1", "firstKklxdm" to "a",
            "firstXkkzId" to "control", "firstNjdmId" to "n", "firstZyhId" to "m", "xkxnm" to "2026",
            "xkxqm" to "12", "rwlx" to "1", "isinxksj" to "1", "sfkxk" to "1", "rlzlkz" to "0",
            "sfktk" to "1", "zckz" to "0", "jzxkf" to "0", "sfqzxk" to "0", "zxfs" to "2",
            "xkzgxf" to "60", "bxqzgxkxf" to "4", "sfyxsksjct" to "1")
        private fun row() = JSONObject().put("kch_id", "ART").put("kch", "101").put("kcmc", "艺术")
            .put("xf","2").put("jxb_id","A").put("jxbmc","A班").put("cxbj","0").put("fxbj","0")
            .put("xxkbj","0").put("jxbzls",if (pair) 2 else 1).put("yxzrs",taken)
            .put("kcgsmc","&lt;font color=red&gt;公选&lt;/font&gt;").put("jxbrl",10).put("jsxx","id/$teacher/讲师").put("do_jxb_id",token)
        override fun read(path: String, fields: Map<String, String>?): String = when {
            path == entry("student") -> (rules + mapOf("xklc" to round, "rlkz" to if (capped) "1" else "0"))
                .map { (k,v) -> "<input id='$k' value='$v'>" }.joinToString("")
            "ChoosedDisplay" in path -> if (selected.isBlank()) "[]" else JSONArray().put(row().put("sxbj",selected)).toString()
            "PartDisplay" in path -> JSONObject().put("tmpList",JSONArray().put(row())).toString()
            "WithKch" in path -> JSONArray().put(row()).toString()
            "YzbZjxb" in path -> JSONArray().put(row().put("rwn1","1")).put(row().put("rwn1","2")
                .put("jxb_id","B").put("jxbmc","配套班").put("xsdm","lab").put("jxbrs",companionTaken)
                .put("do_jxb_id","other")).toString()
            "cxCtKc" in path -> JSONObject().put("flag",guard).toString()
            "YzbDisplay" in path -> ""
            else -> error("unexpected read")
        }
        override fun submit(fields: Map<String, String>): String {
            saved.add(fields)
            selected = accept
            if (reply == "timeout") throw SocketTimeoutException()
            return JSONObject().put("flag",reply).put("msg","学校提示").toString()
        }
        fun portal() = CoursePortal(this,"student").load()
        fun task(mode: Mode = Mode.AUTO): Target {
            val p = portal()
            val offer = p.expand(p.search("艺术").rows.single()).single()
            return Target(offer.pick(if (pair) listOf("B") else emptyList()).first,mode,"test")
        }
        fun run(t: Target, claim: (Target) -> Boolean = { true }) = CourseEngine.check(t,portal(),100000,claim)
    }

    @Test fun alertsNeverWriteEvenInUncappedRound() {
        val s = School()
        val t = s.run(s.task(Mode.ALERT)) { error("unexpected claim") }
        assertEquals("公选",t.choice.main.kind)
        assertTrue(t.available && t.alert.contains("仅提醒"))
        assertTrue(s.saved.isEmpty())
    }
    @Test fun pendingIsDistinctFromAcceptedAndUsesFreshTickets() {
        val s = School()
        val t = s.task()
        s.token = "fresh"
        s.accept = "0"
        val result = s.run(t) { assertEquals(Stage.VERIFY,it.stage); true }
        assertEquals(Stage.DONE,result.stage)
        assertTrue(result.note.contains("待筛选"))
        assertEquals("fresh",s.saved.single()["jxb_ids"])
        assertEquals("0",s.saved.single()["sxbj"])
        assertEquals("(101)艺术 - 2 学分",s.saved.single()["kcmc"])
        assertFalse(Json.encodeToString(result).contains("fresh"))
    }
    @Test fun cappedNeedsAllSeatsAndChecksSelected() {
        val s = School().apply { capped = true; pair = true; companionTaken = 10 }
        var t = s.run(s.task())
        s.taken = 8
        t = s.run(t)
        assertTrue(s.saved.isEmpty())
        s.companionTaken = 9
        s.accept = "1"
        t = s.run(t)
        assertEquals("学校已确认选上",t.note)
        assertEquals("ticket,other",s.saved.single()["jxb_ids"])
        assertEquals("1",s.saved.single()["sxbj"])
        s.run(t)
        assertEquals(1,s.saved.size)
    }
    @Test fun ambiguousResponseAndProcessDeathOnlyRecheck() {
        val s = School().apply { reply = "timeout" }
        var durable = ""
        val t = s.run(s.task()) { durable = Json.encodeToString(it); true }
        assertEquals(Stage.VERIFY,t.stage)
        val restarted = Json.decodeFromString<Target>(durable)
        assertEquals(Stage.VERIFY,s.run(restarted).stage)
        s.selected = "0"
        assertEquals(Stage.DONE,s.run(t).stage)
        assertEquals(1,s.saved.size)
    }
    @Test fun successTextAloneIsInsufficient() {
        val s = School()
        assertEquals(Stage.VERIFY,s.run(s.task()).stage)
    }
    @Test fun failedClaimAndPausedTaskCannotWrite() {
        val s = School()
        val t = s.task()
        s.run(t) { false }
        s.run(t.copy(stage=Stage.PAUSED))
        assertTrue(s.saved.isEmpty())
    }
    @Test fun changedRoundTeacherOrOwnerStops() {
        val s = School()
        val t = s.task()
        s.round = "2"
        assertEquals(Stage.PAUSED,s.run(t).stage)
        s.round = "1"
        s.teacher = "李老师"
        assertTrue(runCatching { s.run(t) }.exceptionOrNull() is CourseIssue)
        s.rules["xh_id"] = "other"
        assertTrue(runCatching { s.portal() }.exceptionOrNull() is CourseIssue)
        assertTrue(s.saved.isEmpty())
    }
    @Test fun constraintsAndConflictPreventWrite() {
        val s = School()
        val t = s.task()
        s.rules["xkzgxf"] = "3"
        assertEquals(Stage.PAUSED,s.run(t).stage)
        s.rules["xkzgxf"] = "60"
        s.guard = "2"
        assertTrue(runCatching { s.run(t) }.exceptionOrNull() is CourseIssue)
        s.selected = "1"
        assertEquals(Stage.DONE,s.run(t).stage)
        assertTrue(s.saved.isEmpty())
    }
    @Test fun explicitFullIsRetryableOnlyInCappedRound() {
        val s = School().apply { reply = "-1"; taken = 8 }
        assertEquals(Stage.PAUSED,s.run(s.task()).stage)
        s.capped = true
        assertEquals(Stage.WATCH,s.run(s.task()).stage)
        s.reply = "0"
        assertEquals(Stage.PAUSED,s.run(s.task()).stage)
    }
    @Test fun overlappingWeeksRespectParity() {
        assertTrue(overlap("星期三第11-13节{2-9周}", "星期三第12节{9-11周}"))
        assertFalse(overlap("星期三第1-3节{1-12周(单)}", "星期三第3节{2-12周(双)}"))
        assertFalse(overlap("星期三第1-3节", "星期四第2节"))
    }
}
