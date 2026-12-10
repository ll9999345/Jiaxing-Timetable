package com.xingheyuzhuan.shiguangschedule

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs

/**
 * Sparse foreground/background samples from ordinary menu lettering only.
 * Match the title AND neighbouring labels. Search vertically so scrolling or
 * different status bar heights cannot redirect a tap. Unknown layouts fail closed.
 */
internal class CardMenu(private val marks:Map<String,Mark>) {
    enum class Step { CODE, SCHOOL, MENU, CARD }
    data class Mark(val x:Int,val y:Int,val width:Int,val height:Int,val dots:IntArray)
    data class Hit(val x:Int,val y:Int)
    companion object {
        fun load(c:Context):CardMenu {
            val json=JSONObject(c.assets.open("card-menu.json").bufferedReader().use { it.readText() })
            return CardMenu(json.keys().asSequence().associateWith { name ->
                val row=json.getJSONArray(name)
                val points=row.getJSONArray(4)
                Mark(row.getInt(0),row.getInt(1),row.getInt(2),row.getInt(3),
                    IntArray(points.length()*2){points.getJSONArray(it/2).getInt(it%2)})
            })
        }
    }

    fun locate(step:Step,pixels:IntArray,w:Int,h:Int,left:Int,top:Int):Hit? {
        if(w<=0 || h<=0 || pixels.size!=w*h)return null
        return locate(step,w,h,left,top) { dst,x,y,width,height ->
            repeat(height) { row ->
                val start=(y+row)*w+x
                pixels.copyInto(dst,row*width,start,start+width)
            }
        }
    }

    // Only copy the narrow search bands. Clear each one before checking the next label.
    fun locate(step:Step,w:Int,h:Int,left:Int,top:Int,
               read:(IntArray,Int,Int,Int,Int)->Unit):Hit? {
        if(w !in 1..1080 || h !in 1..4096)return null
        fun find(name:String,from:Int,to:Int):Hit? {
            val m=marks.getValue(name)
            val begin=maxOf(0,from-top)
            val end=minOf(h-m.height,to-top)
            if(begin>end)return null
            val x0=maxOf(0,m.x-left-12)
            val x1=minOf(w-m.width,m.x-left+12)
            if(x0>x1)return null
            val stride=x1-x0+m.width
            val rows=end-begin+m.height
            val pixels=IntArray(stride*rows)
            try {
                read(pixels,x0,begin,stride,rows)
                val offsets=IntArray(m.dots.size/2){i->m.dots[2*i]+stride*m.dots[2*i+1]}
                var best=0
                var hit:Hit?=null
                for(x in x0..x1){
                    for(y in begin..end){
                        val base=(y-begin)*stride+(x-x0)
                        var score=0
                        var k=0
                        while(k<offsets.size){
                            val delta=((pixels[base+offsets[k]] ushr 8) and 255)-((pixels[base+offsets[k+1]] ushr 8) and 255)
                            if(delta>=65)score++ else if(delta<=-65)score--
                            k+=2
                            if(k==24 && abs(score)<7)break
                        }
                        val quality=abs(score)
                        if(quality<72)continue
                        val candidate=Hit(x+left+m.width/2,y+top+m.height/2)
                        if(hit!=null && abs(candidate.y-hit.y)>6)return null
                        if(quality>best){best=quality;hit=candidate}
                    }
                }
                return hit
            } finally {
                pixels.fill(0)
            }
        }
        fun aligned(target:String,neighbors:List<String>,start:Int,end:Int):Hit? {
            val hit=find(target,start,end) ?: return null
            val mark=marks.getValue(target)
            val dy=hit.y-mark.height/2-mark.y
            for(name in neighbors){
                val expected=marks.getValue(name).y+dy
                if(find(name,expected-5,expected+5)==null)return null
            }
            return hit
        }
        return when(step){
            Step.CODE->if(find("mini",44,254)!=null)aligned("code",listOf("identity","wallet"),490,1480) else null
            Step.SCHOOL->if(find("school",44,254)!=null)aligned("services",listOf("consume"),1650,2480) else null
            Step.MENU->aligned("topup",listOf("travel","renew"),1200,2280)
            Step.CARD->if(find("university",44,254)!=null && find("web",145,270)!=null)aligned("charge",listOf("balance","history"),480,1510) else null
        }
    }
}
