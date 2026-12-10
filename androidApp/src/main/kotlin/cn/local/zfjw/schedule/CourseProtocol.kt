package cn.local.zfjw.schedule

import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.io.IOException
import java.time.*

internal const val SCHOOL_NOTICE="https://jwc.zjxu.edu.cn/content.jsp?urltype=news.NewsContentUrl&wbnewsid=11303&wbtreeid=1046"
internal const val PREFIX="/jwglxt/xsxk/zzxkyzb"
internal const val MODULE="?gnmkdm=N253512"
internal const val SAVE=PREFIX+"jk_xkBcZyZzxkYzb.html"+MODULE
internal fun entry(user:String)=PREFIX+"_cxZzxkYzbIndex.html"+MODULE+"&layout=default&su="+URLEncoder.encode(user,"UTF-8")
internal class CourseIssue(val reason:String):IOException(reason)
internal fun requireCourse(ok:Boolean,msg:String){if(!ok)throw CourseIssue(msg)}
private fun clean(s: String): String {
    // Some departments send an HTML-escaped font tag inside the JSON label.
    val decoded = Jsoup.parseBodyFragment(s).text()
    val value = if ('<' in decoded && '>' in decoded) Jsoup.parseBodyFragment(decoded).text() else decoded
    return value.trim().takeUnless { it in listOf("null", "无", "--") }.orEmpty()
}
private fun JSONObject.s(k:String)=if(isNull(k))"" else optString(k).trim()
private fun JSONObject.id(k:String)=s(k).also{requireCourse(it.matches(Regex("[a-zA-Z0-9_.-]{1,128}")),"学校没有返回完整的教学班编号")}
private fun JSONArray.rows()=List(length()){getJSONObject(it)}
private fun inputs(s:String)=Jsoup.parse(s).select("input[id]").associate{it.id() to it.attr("value")}
private fun teacher(v:String)=v.split(';').map{clean(it.split('/').getOrNull(1)?:it)}.filter{it.isNotBlank()}.distinct().joinToString("、")
private fun className(v:String)=clean(v.split(Regex("(?i)<br\\s*/?>")).first())
private fun text(vararg parts:String)=parts.filter{it.isNotBlank()}.joinToString("  ·  ")
@Serializable internal data class Round(val key:String,val term:String,val name:String,val open:Boolean,val capped:Boolean,val canDrop:Boolean,
    val days:String,val credits:String,val max:String,val categoryMax:String,val reason:String,val currentPlan:Boolean)
@Serializable internal data class MyClass(val course:String,val id:String,val code:String,val title:String,val number:String,val info:String,val time:String,
    val credits:String,val confirmed:Boolean,val category:String)
@Serializable internal data class Group(val key:String,val title:String,val code:String,val credit:String,val classes:Int,val count:Int)
@Serializable internal data class Section(val id:String,val number:String,val teacher:String,val time:String,val place:String,val school:String,
    val campus:String,val kind:String,val note:String,val taken:Int,val capacity:Int,val group:String="",val groupName:String=""){
    val available:Int? get()=if(capacity<0||taken<0)null else (capacity-taken).coerceAtLeast(0)
    fun occupancy(capped:Boolean):String{
        val ratio="已报 "+(if(taken<0)"—" else taken.toString())+" / 容量 "+(if(capacity<0)"—" else capacity.toString())
        return (if(!capped)"不限额" else available?.let{if(it==0)"已满" else "余 $it 名"}?:"余量未知")+"  ·  "+ratio
    }
    fun info()=text(teacher,time,place,campus)
    fun identity()=copy(taken=-1,capacity=-1)
}
@Serializable internal data class Choice(val round:Round,val course:Group,val main:Section,val parts:List<Section>,val flags:String){
    val all get()=listOf(main)+parts
    val key get()=course.key+"."+main.id
    fun same(other:Choice)=round.key==other.round.key&&round.capped==other.round.capped&&round.canDrop==other.round.canDrop&&
        course.copy(classes=0,count=0)==other.course.copy(classes=0,count=0)&&flags==other.flags&&all.map{it.identity()}==other.all.map{it.identity()}
    fun ready()=!round.capped||all.all{(it.available?:0)>0}
    fun availability()=all.minByOrNull{it.available?:-1}!!.occupancy(round.capped)
}
internal data class Page(val rows:List<Group>,val more:Boolean)
internal data class Live(val section:Section,val token:String,val raw:JSONObject)
internal data class Offer(val course:Group,val main:Live,val children:List<Live>,val flags:String){
    val groups get()=children.groupBy{it.section.group}
    fun pick(ids:List<String>):Pair<Choice,String>{
        val selected=groups.values.map{options->options.singleOrNull{it.section.id in ids}?:throw CourseIssue("请重新选择每组配套教学班")}
        requireCourse(ids.size==selected.size,"配套班已调整，请重新核对")
        val tokens=(listOf(main)+selected).map{it.token}
        requireCourse(tokens.all{it.isNotBlank()&&!it.contains(',')},"教学班提交信息不完整，请重新查询")
        return Choice(round,course,main.section,selected.map{it.section},flags) to tokens.joinToString(",")
    }
    lateinit var round:Round
}
internal interface CourseWire {
    fun read(path:String,fields:Map<String,String>?=null):String
    fun submit(fields:Map<String,String>):String
}
internal data class Category(val type:String,val control:String,val grade:String,val major:String,val title:String)
internal class CoursePortal(private val io:CourseWire,private val user:String){
    private val v=linkedMapOf<String,String>()
    private fun value(k:String)=v[k].orEmpty()
    private fun fields(keys:String)=keys.split(" ").associateWith{value(it)}.toMutableMap()
    private fun read(action:String,data:Map<String,String>)=io.read(PREFIX+"_"+action+".html"+MODULE,data)
    private val common="rwlx xkly bklx_id xqh_id jg_id zyh_id zyfx_id njdm_id bh_id xbm xslbdm ccdm xsbj sfkknj sfkkzy kzybkxy sfznkx zdkxms sfkxq sfkcfx kkbk kkbkdj xkxnm xkxqm kklxdm rlkz"
    lateinit var round:Round
    var categories=listOf<Category>()
    var category=0
    var mine=listOf<MyClass>()
    private val headers=linkedMapOf<String,List<JSONObject>>()
    fun load(control:String=""):CoursePortal{
        val html=io.read(entry(user));v.clear();headers.clear();mine=emptyList();v.putAll(inputs(html))
        requireCourse(value("xh_id")==user,"教务身份不匹配或会话已失效，请在我的核对教务账号")
        val year=value("xkxnmc");val term=value("xkxqmc")
        val label=if(year.isBlank())"自主选课" else "$year 学年 · 第 ${term} 学期"
        val plan=value("xkxnm")=="2026"&&value("xkxqm")=="12"
        if(value("iskxk")!="1"){
            round=Round("",label,"暂未开放",false,false,false,"","","","","学校暂未开放自主选课，请按教务处通知核对时间",plan)
            return this
        }
        val first=Category(value("firstKklxdm"),value("firstXkkzId"),value("firstNjdmId"),value("firstZyhId"),"本轮课程")
        val tabs=Jsoup.parse(html).select("[onclick*=queryCourse]").mapNotNull{a->
            val t=Regex("""['"]([^'"]*)['"]""").findAll(a.attr("onclick")).map{it.groupValues[1]}.toList()
            if(t.size<4)null else Category(t[0],t[1],t[2],t[3],a.text())
        }
        categories=(tabs+first).filter{it.control.isNotBlank()}.distinctBy{it.control}
        val cat=categories.firstOrNull{it.control==(control.ifBlank{first.control})}?:throw CourseIssue("选课类别或轮次已改变，请刷新后重新选择")
        category=categories.indexOf(cat)
        v.putAll(mapOf("kklxdm" to cat.type,"xkkz_id" to cat.control,"njdm_id" to cat.grade,"zyh_id" to cat.major,"jg_id" to value("jg_id_1")))
        v.putAll(inputs(read("cxZzxkYzbDisplay",fields("xkkz_id xszxzt")+mapOf("kspage" to "0","jspage" to "0"))))
        requireCourse(listOf("xkxnm","xkxqm","xklc","xkkz_id","kklxdm","njdm_id","zyh_id","rwlx","isinxksj","sfkxk","rlkz","rlzlkz","sfktk","zckz","jzxkf","sfqzxk").all{value(it).isNotEmpty()},"学校未返回完整的选课规则，请刷新")
        val reason=when{
            value("isinxksj")!="1"->"当前不在本类别选课时间内"
            value("sfkxk")!="1"||value("jzxkf")!="0"->"学校暂不允许当前账号选课"
            value("zckz")=="1"&&value("bdzcbj") !in listOf("2","3")->"请先核对学籍注册状态"
            else->""
        }
        val key=fields("xkxnm xkxqm xklc kklxdm xkkz_id").values.joinToString("|")
        val left=value("syts").toIntOrNull()?.let{if(it>1)"约 $it 天" else value("syxs").takeIf{h->h.isNotEmpty()}?.let{h->"约 $h 小时"}.orEmpty()}.orEmpty()
        round=Round(key,label,value("xklcmc"),reason.isEmpty(),value("rlkz")=="1"||value("rlzlkz")=="1",value("sfktk")=="1",left,value("zxfs"),value("xkzgxf"),value("bxqzgxkxf"),reason,plan)
        refreshChosen()
        return this
    }
    fun refreshChosen():List<MyClass>{
        val result=JSONArray(read("cxZzxkYzbChoosedDisplay",fields("jg_id zyh_id njdm_id zyfx_id bh_id xkxnm xkxqm xkly"))).rows()
        mine=result.map{r->MyClass(r.id("kch_id"),r.id("jxb_id"),r.s("kch"),clean(r.s("kcmc")),className(r.s("jxbmc")),
            text(teacher(r.s("jsxx")),clean(r.s("jxdd"))),clean(r.s("sksj")),r.s("xf"),r.s("sxbj")=="1",r.s("kklxpx"))}
        return mine
    }
    fun search(query:String,page:Int=0):Page{
        requireCourse(page in 0..999&&round.key.isNotEmpty(),"请先刷新本轮信息")
        val data=fields(common+" sfkgbcx sfrxtgkcxd tykczgxdcs xkzgbj")
        if(value("jxbzbkg")=="1")data["jxbzb"]=value("jxbzb")
        if(value("jxbzhkg")=="1")data["zh"]=value("zh")
        query.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}.forEachIndexed{i,s->data["filter_list[$i]"]=s}
        data["kspage"]=(page*10+1).toString();data["jspage"]=(page*10+10).toString()
        val payload=JSONObject(read("cxZzxkYzbPartDisplay",data))
        val all=payload.getJSONArray("tmpList").rows()
        if (page == 0) headers.clear()
        val grouped=all.groupBy{it.id("kch_id")}
        val rows=grouped.map{(key,list)->
            val items=list.distinctBy{it.id("jxb_id")};headers[key]=items
            val r=items.first();Group(key,clean(r.s("kcmc")),r.s("kch"),r.s("xf"),items.size,items.sumOf{it.optInt("yxzrs",0)})
        }
        return Page(rows,grouped.size>=10||all.any{it.optInt("kcrow",0)>=(page+1)*10})
    }
    private fun section(r:JSONObject,h:JSONObject,sub:Boolean=false)=Section(r.id("jxb_id"),className(h.s("jxbmc")),teacher(r.s("jsxx")),
        clean(r.s("sksj")),clean(r.s("jxdd")),clean(r.s("kkxymc")),clean(r.s("xqumc")),text(clean(r.s("kcxzmc")),clean(r.s("kcgsmc"))),clean(r.s("xkbz")),
        h.s(if(sub)"jxbrs" else "yxzrs").toIntOrNull()?:-1,r.s("jxbrl").toIntOrNull()?:-1,if(sub)r.s("xsdm") else "",if(sub)r.s("xsmc") else "")
    private fun parts(h:JSONObject,main:Live):List<Live>{
        val n=h.optInt("jxbzls",0);requireCourse(n>=1,"学校未给出教学班组成")
        if(n==1)return emptyList()
        val f=fields("xkxnm xkxqm xkly rlkz rlzlkz rwlx zyfx_id bh_id zyh_id njdm_id sfkknj sfkkzy zh sfznkx kklxdm xh_id bklx_id kkbk kkbkdj")
        f.putAll(mapOf("jxb_id" to main.token,"jxbzls" to n.toString(),"syqz" to "100","fxbj" to h.s("fxbj"),"cxbj" to h.s("cxbj")))
        val rows=JSONArray(read("xkZyDisplayZzxkYzbZjxb",f)).rows()
        val parent=rows.singleOrNull{it.s("rwn1")=="1"&&it.s("jxb_id")==main.section.id}
        requireCourse(parent!=null,"配套班信息不完整，请在教务系统核对")
        val subs=rows.filter{it.s("rwn1")!="1"}.map{Live(section(it,it,true),it.s("do_jxb_id"),it)}
        requireCourse(subs.all{it.section.group.isNotBlank()&&it.raw.s("kch_id")==h.s("kch_id")}&&subs.distinctBy{it.section.group}.size==n-1,"配套班有变化，请重新查询")
        return subs
    }
    fun expand(g:Group,only:String=""):List<Offer>{
        val heads=headers[g.key]?:throw CourseIssue("请重新查询课程")
        val h=heads.first();val data=fields(common+" xkkz_id")
        data.putAll(mapOf("kch_id" to g.key,"cxbj" to h.s("cxbj"),"fxbj" to h.s("fxbj")))
        val rows=JSONArray(io.read(PREFIX+"jk_cxJxbWithKchZzxkYzb.html"+MODULE,data)).rows().associateBy{it.id("jxb_id")}
        return heads.filter{only.isEmpty()||it.s("jxb_id")==only}.map{head->
            val r=rows[head.s("jxb_id")]?:throw CourseIssue("教学班有变化，请刷新")
            val main=Live(section(r,head),r.s("do_jxb_id"),head)
            Offer(g,main,parts(head,main),listOf(head.s("cxbj"),head.s("fxbj"),head.s("xxkbj"),value("sfqzxk")).joinToString("|")).also{it.round=round}
        }
    }
    fun resolve(saved:Choice):Pair<Choice,String>{
        requireCourse(round.key==saved.round.key,"选课轮次已变，需重新确认")
        val g=search(saved.course.code).rows.singleOrNull{it.key==saved.course.key}?:throw CourseIssue("本轮未找到原课程，请核对")
        val offer=expand(g,saved.main.id).singleOrNull()?:throw CourseIssue("原教学班已改变，请核对")
        return offer.pick(saved.parts.map{it.id}).also{requireCourse(saved.same(it.first),"教师、时间、地点或选课规则已变化，请重新确认")}
    }
    fun verdict(c:Choice):String? {
        if (round.key.split('|').take(2) != c.round.key.split('|').take(2)) return null
        val exact=mine.find{it.id==c.main.id&&it.course==c.course.key}?:return null
        return if(exact.confirmed)"学校已确认选上" else "已列入学校已选，待筛选"
    }
    fun restriction(c:Choice):String?{
        if(!round.open)return round.reason
        if(mine.any{it.course==c.course.key||it.code==c.course.code})return "同一课程已在已选列表，不换班、不退课"
        if(value("sfqzxk")!="0")return "本类别需要填写权重，请在学校页面处理"
        if(c.flags.substringBefore('|')!="0")return "重修课程需在学校页面确认"
        if(c.flags.split('|').getOrNull(1)!="0")return "辅修课程需在学校页面确认"
        if(value("kxqxktskg")=="1"&&value("sfkxq")=="1"&&headers[c.course.key]!=null)return "请在学校页面核对跨校区要求"
        val credits=c.course.credit.toBigDecimalOrNull()?:return "无法核对课程学分"
        val same=mine.filter{it.category==value("kklxpx")}.distinctBy{it.course}
        val groupCredits=same.fold(java.math.BigDecimal.ZERO){sum,r->sum+(r.credits.toBigDecimalOrNull()?:return "无法核对已选学分")}
        val total=value("zxfs").toBigDecimalOrNull()?:return "无法核对本学期已选学分"
        fun over(k:String,n:java.math.BigDecimal)=value(k).toBigDecimalOrNull()?.let{it.signum()>0&&n>it}?:false
        if(over("xkzgxf",total+credits)||over("bxqzgxkxf",groupCredits+credits))return "超过学校本轮学分上限"
        if(over("xkzgmc",(mine.distinctBy{it.course}.size+1).toBigDecimal())||over("bxqzgxkmc",(same.size+1).toBigDecimal()))return "超过学校本轮门数上限"
        mine.firstOrNull{m->c.all.any{overlap(it.time,m.time)}}?.let{return "与已选《${it.title}》上课时间冲突"}
        return null
    }
    fun prepare(c:Choice,token:String):Map<String,String>{
        requireCourse(c.round.key==round.key&&c.ready(),"当前不满足提交条件")
        restriction(c)?.let{throw CourseIssue(it)}
        if(value("sfyxsksjct")=="1"){
            val data=fields("xkxnm xkxqm")+mapOf("jxb_ids" to token,"kch_id" to c.course.key)
            requireCourse(JSONObject(read("cxCtKcZyZzxkYzb",data)).s("flag")=="1","学校提示时间冲突或需要确认，请在教务系统核对")
        }
        requireCourse(c.course.code.isNotBlank() && c.main.number.isNotBlank(), "缺少课程号或教学班，请在学校页面核对")
        val flags=c.flags.split('|')
        return fields("rwlx rlkz rlzlkz xkkz_id njdm_id zyh_id kklxdm xklc xkxnm xkxqm")+
            mapOf("jxb_ids" to token,"kch_id" to c.course.key,"kcmc" to "(${c.course.code})${c.course.title} - ${c.course.credit} 学分",
                "sxbj" to if(round.capped)"1" else "0","xxkbj" to flags[2],"qz" to "0","cxbj" to flags[0])
    }
    fun send(data:Map<String,String>)=JSONObject(io.submit(data))
}
private val slotPattern=Regex("""星期([一二三四五六日天])第([0-9]+)(?:-([0-9]+))?节(?:\{([^}]*)\})?""")
private fun weeks(raw:String):Set<Int>{
    val out=mutableSetOf<Int>()
    for(part in raw.split(',', '，')){
        val match=Regex("""(\d+)(?:-(\d+))?""").find(part)?:continue
        val a=match.groupValues[1].toIntOrNull()?:continue
        val b=match.groupValues[2].toIntOrNull()?:a
        if(a !in 1..64||b !in a..64)continue
        out.addAll((a..b).filter{("单" !in part||it%2==1)&&("双" !in part||it%2==0)})
    }
    return out
}
internal fun overlap(a:String,b:String)=slotPattern.findAll(a).any{x->slotPattern.findAll(b).any{y->
    fun end(m:MatchResult)=m.groupValues[3].toIntOrNull()?:m.groupValues[2].toInt()
    val wx=weeks(x.groupValues[4]);val wy=weeks(y.groupValues[4])
    x.groupValues[1].replace("天","日")==y.groupValues[1].replace("天","日")&&x.groupValues[2].toInt()<=end(y)&&y.groupValues[2].toInt()<=end(x)&&
        (wx.isEmpty()||wy.isEmpty()||wx.intersect(wy).isNotEmpty())
}}
