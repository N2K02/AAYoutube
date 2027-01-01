package com.aayoutube.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NativePlayerStateParityTest {
    @Test fun canonicalGeneratedStatesHaveExactNativeParity(){
        if(System.getProperty("aay.requireNativeTimedText")!="true")return
        val random=Random(911)
        repeat(600){i->
            val state=JSONObject()
            for(key in listOf("id","title","artist","art","follow")) if(random.nextBoolean())
                state.put(key, listOf("", "Café 🧪","synthetic-$i","https://example.test/art").random(random))
            for(key in listOf("playing","userPaused","buffering","stuck","ended","live","ad","next","prev"))
                if(random.nextBoolean())state.put(key,random.nextBoolean())
            if(random.nextBoolean())state.put("pos",random.nextInt(-100,12_000)/4.0)
            if(random.nextBoolean())state.put("dur",random.nextInt(0,24_000)/4.0)
            if(random.nextBoolean())state.put("rate",random.nextInt(1,8)/4.0)
            if(random.nextBoolean())state.put("qualityReloadMs",random.nextInt(-15_000,35_000))
            val queue=JSONArray()
            repeat(random.nextInt(60)){q->queue.put(JSONObject().put("id",if(q%7==0)"" else "x-$q").put("t","Track 🧪 $q").put("a","Fixture"))}
            if(random.nextBoolean())state.put("queue",queue)
            val raw=state.toString()
            val managed=StateReportParser.managed(raw)
            assertNotNull(managed)
            assertEquals(managed,StateReportParser.native(raw))
            assertEquals(managed,StateReportParser.decode(raw))
        }
        assertTrue(StateReportParser.verified())
    }

    @Test fun unsupportedAndMalformedInputsRetainManagedBehavior(){
        val cases=listOf("""{"playing":"true"}""","""{"id":null}""","""{"title":"\u0041"}""",
            """{"pos":1e2}""","""{"pos":-0}""","""{"queue":[1,{"id":"x"}]}""",
            """{"qualityReloadMs":0.5}""","""{"qualityReloadMs":99999999999999999999}""",
            """{"id":"x","id":"y"}""","""{"queue":[{}],}""","""{} trailing""",
            """{"unknown":{}}""","""{"dur":01}""","""{"id":""")
        for(raw in cases){
            assertNull(StateReportParser.native(raw))
            assertEquals(StateReportParser.managed(raw),StateReportParser.decode(raw))
        }
        assertNull(StateReportParser.native(" ".repeat(65_537)))
        assertNull(StateReportParser.unpack("{}",LongArray(10)))
        assertNull(StateReportParser.unpack("{}",LongArray(11){if(it==5||it==10)0 else Long.MAX_VALUE}))
        assertNull(StateReportParser.unpack("{}",LongArray(11){if(it==5)0 else if(it==10)41 else -1}))
    }
}
