package cn.local.zfjw.schedule

import com.xingheyuzhuan.shiguangschedule.CardMenu
import com.xingheyuzhuan.shiguangschedule.CardMenu.Step
import org.junit.Assert.*
import org.junit.Test

class CardMenuTest {
    private val names=mapOf("mini" to (400 to 145),"identity" to (120 to 1000),
        "wallet" to (450 to 1000),"code" to (800 to 1000),"university" to (414 to 140),
        "web" to (390 to 203),"charge" to (116 to 1090),"balance" to (448 to 1090),
        "history" to (790 to 1090),"travel" to (199 to 1750),"topup" to (199 to 1906),"renew" to (199 to 2055))
    private val marks=names.mapValues { (key,pos) ->
        val random=kotlin.random.Random(key.hashCode())
        val dots=IntArray(384){i->if(i%2==0)random.nextInt(2,98) else random.nextInt(2,48)}
        CardMenu.Mark(pos.first,pos.second,100,50,dots)
    }
    private val menu=CardMenu(marks)
    private fun screen(labels:List<String>,dy:Int=0,left:Int=0,top:Int=0,w:Int=1080,h:Int=2376):IntArray {
        val pixels=IntArray(w*h){0xff777777.toInt()}
        labels.forEach { name ->
            val m=marks.getValue(name)
            for(i in m.dots.indices step 2){
                val y=m.y+m.dots[i+1]-top+(if(m.y>400)dy else 0)
                pixels[y*w+m.x+m.dots[i]-left]=if(i%4==0)-1 else 0xff000000.toInt()
            }
        }
        return pixels
    }
    private fun locate(step:Step,vararg names:String,dy:Int=0)=menu.locate(step,screen(names.toList(),dy),1080,2376,0,0)
    @Test fun scrolledPaymentMenuFindsActualLabel(){
        assertEquals(CardMenu.Hit(850,865),locate(Step.CODE,"mini","identity","wallet","code",dy=-160))
    }
    @Test fun unrelatedOrIncompleteScreenDoesNothing(){
        assertNull(locate(Step.CODE,"identity","wallet","code"))
        assertNull(locate(Step.CODE,"mini","code"))
        assertNull(locate(Step.CARD,"charge","balance","history","university"))
        assertNull(locate(Step.CARD,"web","university","charge"))
    }
    @Test fun requiresFullSchoolHeaderAndThreeOptions(){
        assertEquals(CardMenu.Hit(166,1115),locate(Step.CARD,"web","university","charge","balance","history"))
    }
    @Test fun popupCoordinatesAreRelativeToItsWindow(){
        val pixels=screen(listOf("travel","topup","renew"),left=141,top=1691,w=423,h=514)
        assertEquals(CardMenu.Hit(249,1931),menu.locate(Step.MENU,pixels,423,514,141,1691))
        assertNull(menu.locate(Step.MENU,pixels,423,514,0,0))
    }

    @Test fun readsOnlySearchBandsAndClearsEvenAfterAMatch(){
        val pixels=screen(listOf("web","university","charge","balance","history"))
        val reads=mutableListOf<IntArray>()
        val hit=menu.locate(Step.CARD,1080,2376,0,0) { dst,x,y,w,h ->
            assertTrue(reads.all { a -> a.all { it==0 } })
            reads.add(dst)
            repeat(h){ row ->
                val i=(y+row)*1080+x
                pixels.copyInto(dst,row*w,i,i+w)
            }
        }
        assertEquals(CardMenu.Hit(166,1115),hit)
        assertEquals(5,reads.size)
        assertTrue(reads.sumOf { it.size }<pixels.size/8)
        assertTrue(reads.all { a -> a.all { it==0 } })
    }

    @Test fun unrelatedTitleSkipsTheRestOfThePage(){
        var calls=0
        assertNull(menu.locate(Step.CARD,1080,2376,0,0) { _,_,y,_,h ->
            calls++
            assertTrue(y+h<350)
        })
        assertEquals(1,calls)
    }

    @Test fun clearsTemporaryPixelsWhenTheReaderFails(){
        var buffer=IntArray(0)
        val result=runCatching {
            menu.locate(Step.CODE,1080,2376,0,0) { dst,_,_,_,_ ->
                buffer=dst
                dst.fill(-1)
                error("window changed")
            }
        }
        assertTrue(result.isFailure)
        assertTrue(buffer.isNotEmpty() && buffer.all { it==0 })
    }

    @Test fun duplicateRechargeLabelsDoNotTriggerATap(){
        val src=screen(listOf("web","university","charge","balance","history"))
        val start=1090*1080
        src.copyInto(src,start+190*1080,start,start+50*1080)
        assertNull(menu.locate(Step.CARD,src,1080,2376,0,0))
    }

    @Test fun unsupportedWindowDoesNotReadAnyPixels(){
        for((w,h) in listOf(0 to 500,1081 to 1920,1080 to 4500,1 to 10)){
            assertNull(menu.locate(Step.CODE,w,h,0,0) { _,_,_,_,_ -> error("unexpected read") })
        }
    }
}
