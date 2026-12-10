package cn.local.jxda.assistant;
import android.content.*;
import org.json.*;
import java.util.*;

final class RepairChecks {
    static int n;
    static void check(boolean value,String message){n++;if(!value)throw new AssertionError(message);}
    static void cancellationAndHealth(Context c) throws Exception {
        SharedPreferences prefs = RecoveryWorker.prefs(c);
        prefs.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
        GrabLedger ledger = new GrabLedger(prefs);
        String record = new JSONObject().put("title","本地退报测试").put("source","automatic").toString();
        ledger.booked("3016",record);
        class School implements SingleCancellation.Portal {
            boolean registered=true, offline=false, ambiguous=false, wrongId=false;
            int writes;
            public boolean loggedIn(){return !offline;}
            public JSONObject detail(String id) throws Exception {
                return new JSONObject().put("extend", new JSONObject().put("sfbm",registered)
                        .put("hd",new JSONObject().put("id",wrongId?"999":id)));
            }
            public void withdraw(String id) throws Exception {
                check(ledger.excluded(id), "cancellation contacted school before saving the exclusion");
                writes++; registered=false;
                if (ambiguous) throw new java.io.IOException("lost_reply");
            }
        }
        School school = new School();
        school.ambiguous=true;
        check(SingleCancellation.CONFIRMED.equals(SingleCancellation.withdraw(ledger,school,"3016")), "lost withdrawal response not reconciled");
        check(school.writes==1 && !ledger.ids("booked_ids").contains("3016") && ledger.excluded("3016"), "withdrawal not recorded");
        check(SingleCancellation.CONFIRMED.equals(SingleCancellation.withdraw(ledger,school,"3016")) && school.writes==1, "duplicate withdrawal");
        check(!ledger.booked("3016",record) && EnrollmentResults.get(prefs,"3016").optBoolean("inactive"), "stale confirmation revived a cancelled activity");
        ledger.setWatches(new HashSet<>(Arrays.asList("3016","3017")));
        check(!ledger.ids("watch_ids").contains("3016") && ledger.ids("watch_ids").contains("3017"), "manual watch bypassed exclusion");
        VerificationRunner.FakePortal p = new VerificationRunner.FakePortal();
        VerificationRunner.Harness runner = new VerificationRunner.Harness(c,p);
        runner.pendingOpen.put("3016", MobileApi.serverNow()-1000);
        runner.inspect("3016"); runner.inspect("3016");
        check(p.submits==0 && !runner.pendingOpen.containsKey("3016") && !new GrabLedger(prefs).claim("3016"), "restart or due opening re-enrolled a cancellation");
        prefs.edit().remove("optout_ids").commit();
        check(!ledger.claim("3016") && !PreheatWatch.queue(prefs,"3016",p.ext.getJSONObject("hd"),MobileApi.serverNow()+60000), "historical confirmed result was submitted or watched again after incomplete restore");
        runner.inspect("3016");
        check(ledger.excluded("3016"), "school cancellation not recovered from a legacy result");
        ledger.booked("3017",record);school.registered=true;school.offline=true;
        check(SingleCancellation.UNKNOWN.equals(SingleCancellation.withdraw(ledger,school,"3017")) && ledger.ids("booked_ids").contains("3017") && ledger.excluded("3017") && school.writes==1,"offline cancellation reported success or lost protection");
        school.offline=false;school.wrongId=true;
        check(SingleCancellation.UNKNOWN.equals(SingleCancellation.withdraw(ledger,school,"3017")) && school.writes==1,"wrong event was cancelled");
        prefs.edit().clear().commit();
        long now=System.currentTimeMillis();
        prefs.edit().putLong("service_started_at",now-600_000).putLong("last_cycle_at",now-300_000).putLong("service_pulse_at",now).commit();
        check(MonitorHealth.stale(prefs,now),"heartbeat misreported as successful school check");
        MonitorHealth.activityRead(c);
        check(!MonitorHealth.stale(prefs,now+1000),"ongoing valid reads mistaken for a stopped monitor");
        check(MonitorHealth.stale(prefs,now+200_000),"actual outage hidden");
        prefs.edit().putLong(MonitorHealth.LAST_READ,now+86400_000).commit();
        check(MonitorHealth.stale(prefs,now),"clock change falsely proved monitor healthy");
        prefs.edit().clear().commit();
    }

    static void waitRemote() throws Exception {
        long end=System.currentTimeMillis()+3000;
        while((!EnrollmentResults.SENDING.isEmpty()||!ShareChannel.SENDING.isEmpty())&&System.currentTimeMillis()<end)Thread.sleep(10);
        check(EnrollmentResults.SENDING.isEmpty()&&ShareChannel.SENDING.isEmpty(),"notification publisher did not finish");
    }
    static void notificationChecks(Context c,SharedPreferences p)throws Exception {
        p.edit().clear().putBoolean("auto_revive",true).putInt("control_version",7).putBoolean("repeat_unread",true).commit();
        GrabLedger l=new GrabLedger(p);
        JSONObject r=new JSONObject().put("title","示例").put("place","甲楼").put("source","automatic").put("credit",0.5).put("requirements","签到签退");
        l.booked("41",r.toString());
        EnrollmentResults.Local original=EnrollmentResults.local;
        try{
            EnrollmentResults.local=(ctx,id,record)->true;
            for(int i=0;i<5;i++){
                p.edit().putString(EnrollmentResults.PREFIX+"41",EnrollmentResults.get(p,"41").put("next_local_at",0).toString()).commit();
                EnrollmentResults.pump(c);
            }
            r=EnrollmentResults.get(p,"41");
            check(r.optInt("local_post_count")==3&&r.optLong("ack_at")==0,"repeat cap or read state");
            android.app.Notification n=ActivityNotice.result(c,"41",r);
            check(n.extras.getCharSequence("android.title").toString().contains("报名成功"),"result title");
            check(n.extras.getCharSequence("android.bigText").toString().contains("签到签退"),"expanded details");
            check(n.actions.length==1&&!n.contentIntent.equals(ActivityNotice.open(c,"42",false)),"distinct event navigation");
            Intent ack=new Intent().putExtra("event","41").putExtra("revision",r.optInt("revision"));
            ResultAckReceiver receiver=new ResultAckReceiver();
            EnrollmentResults.revise(p,"41",new JSONObject().put("place","乙楼"));
            receiver.onReceive(c,ack);
            r=EnrollmentResults.get(p,"41");
            check(r.optLong("ack_at")==0&&r.optString("update_reason").contains("地点"),"stale receipt masked venue update");
            receiver.onReceive(c,ack.putExtra("revision",r.optInt("revision")));
            check(EnrollmentResults.get(p,"41").optLong("ack_at")>0&&l.ids("booked_ids").contains("41"),"ack changed enrollment");
            long begin=MobileApi.serverNow()+120000;
            check(PreheatWatch.queue(p,"42",new JSONObject().put("mc","预热").put("yjf",true).put("xs",8).put("hdjj","签到签退可得0.5积分").put("hdjssj","2027-03-01 12:00:00"),begin),"watch queue");
            JSONObject w=PreheatWatch.get(p,"42");
            android.app.Notification advance=ActivityNotice.advance(c,"42",w);
            check(advance.getTimeoutAfter()>0&&advance.getTimeoutAfter()<=121000&&advance.extras.getBoolean("android.chronometerCountDown"),"advance expiry or countdown");
            check(advance.extras.getCharSequence("android.bigText").toString().contains("有积分")&&!advance.contentIntent.equals(ActivityNotice.open(c,"42",false)),"advance credit or target");
            Intent seen=new Intent().putExtra("event","42").putExtra("watch",true).putExtra("revision",0);
            receiver.onReceive(c,seen);
            check(PreheatWatch.get(p,"42").optLong("notice_ack_at")==0,"stale advance action");
            receiver.onReceive(c,seen.putExtra("revision",w.optInt("revision")));
            check(PreheatWatch.get(p,"42").optLong("notice_ack_at")>0&&l.ids("auto_watch_ids").contains("42")&&!l.ids("booked_ids").contains("42"),"watch acknowledgement changed enrollment");
            JSONObject prior=EnrollmentResults.get(p,"41");
            JSONArray history=new JSONArray().put(new JSONObject().put("hdjl",new JSONObject().put("id",41).put("mc","示例").put("yjf",true).put("xs",0).put("hdjj","提供1积分")));
            check(ActivityPoints.fillHistory(p,history)==1&&ActivityPoints.fillHistory(p,history)==0,"history was not idempotent");
            JSONObject enriched=EnrollmentResults.get(p,"41");
            check(enriched.optInt("revision")==prior.optInt("revision")&&enriched.optLong("ack_at")==prior.optLong("ack_at")&&enriched.optInt("local_post_count")==prior.optInt("local_post_count"),"points replayed historical receipts");
            check(ActivityPoints.label(enriched).equals("有积分")&&ActivityPoints.label(new JSONObject(p.getString("booked_41","{}"))).equals(ActivityPoints.label(enriched)),"points missing from one ledger");
            check(!EnrollmentResults.details(enriched).contains("学时")&&!EnrollmentResults.details(enriched).contains("积分")&&!PreheatWatch.details(w).contains("有积分")&&ShareChannel.message(enriched,"41").contains("有积分")&&EnrollmentResults.body(enriched).contains("有积分"),"wrong points in details or sharing");
            check(!advance.extras.getCharSequence("android.bigText").toString().contains("0.5"),"notice leaked an estimated amount");
            check(!EnrollmentResults.details(enriched).contains("有积分")&&ActivityNotice.summary(enriched).startsWith("有积分"),"points label escaped notification");
            l.cancelled("41");String before=EnrollmentResults.get(p,"41").toString();EnrollmentResults.pump(c);
            check(before.equals(EnrollmentResults.get(p,"41").toString()),"notification cleanup rewrote history");
        }finally{EnrollmentResults.local=original;}
    }
    static int run(Context c) throws Exception {
        n=0;
        cancellationAndHealth(c);
        SharedPreferences p=RecoveryWorker.prefs(c);
        EnrollmentResults.Local savedLocal=EnrollmentResults.local;
        Alerts.Publisher savedPublisher=EnrollmentResults.publisher;
        Alerts.Publisher savedSharePublisher=ShareChannel.publisher;
        try {
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            java.util.concurrent.atomic.AtomicInteger posted=new java.util.concurrent.atomic.AtomicInteger();
            EnrollmentResults.local=(context,id,result)->posted.incrementAndGet()>1;
            GrabLedger ledger=new GrabLedger(p);
            ledger.booked("8",new JSONObject().put("title","测试报名").put("source","automatic").put("at",1).toString());
            check(EnrollmentResults.get(p,"8").has("id"),"booking and notification outbox were not saved together");
            EnrollmentResults.pump(c);
            JSONObject result=EnrollmentResults.get(p,"8");
            check(result.optLong("ack_at")==0&&result.optInt("local_post_count")==0,"blocked local notification counted as received");
            result.put("next_local_at",0);p.edit().putString(EnrollmentResults.PREFIX+"8",result.toString()).commit();
            EnrollmentResults.pump(c);result=EnrollmentResults.get(p,"8");
            check(result.optInt("local_post_count")==1&&result.optLong("ack_at")==0,"retry failed or posting fabricated acknowledgement");
            EnrollmentResults.pump(c);check(posted.get()==2,"native reminders were not throttled");
            p.edit().putString(EnrollmentResults.PREFIX+"8",result.put("next_local_at",0).toString()).commit();
            EnrollmentResults.pump(c);check(posted.get()==2,"default repeated a posted notification");
            check(EnrollmentResults.get(p,"8").optLong("ack_at")==0,"default set an implicit receipt");
            p.edit().putString("ntfy_topic","qa-only").commit();
            java.util.concurrent.atomic.AtomicInteger remoteCalls=new java.util.concurrent.atomic.AtomicInteger();
            EnrollmentResults.publisher=(topic,title,body)->{remoteCalls.incrementAndGet();return true;};
            EnrollmentResults.pump(c);waitRemote();check(remoteCalls.get()==0,"remote delivery was not opt-in");
            p.edit().putBoolean("remote_push_enabled",true).commit();
            EnrollmentResults.publisher=(topic,title,body)->false;EnrollmentResults.pump(c);waitRemote();
            result=EnrollmentResults.get(p,"8");
            check(result.optLong("remote_failed_at")>0&&result.optLong("remote_accepted_at")==0,"remote failure reported acceptance");
            result.put("next_remote_at",0);p.edit().putString(EnrollmentResults.PREFIX+"8",result.toString()).commit();
            EnrollmentResults.publisher=(topic,title,body)->true;EnrollmentResults.pump(c);waitRemote();
            result=EnrollmentResults.get(p,"8");
            check(result.optInt("remote_attempts")==2&&result.optLong("remote_accepted_at")>0&&result.optLong("ack_at")==0,"remote retry or acceptance/receipt boundary failed");
            EnrollmentResults.acknowledge(c,"8");EnrollmentResults.pump(c);
            check(EnrollmentResults.get(p,"8").optLong("ack_at")>0&&posted.get()==2,"explicit receipt failed to stop reminders");
            new GrabLedger(p).booked("8",new JSONObject().put("title","duplicate").toString());
            check(EnrollmentResults.get(p,"8").optLong("ack_at")>0,"reconciliation erased the receipt");
            EnrollmentResults.requirements(p,"8","扫码进群并填写问卷");
            check(EnrollmentResults.get(p,"8").optLong("ack_at")==0&&EnrollmentResults.get(p,"8").optLong("next_local_at")==0,"new follow-up requirement did not reopen its reminder");
            EnrollmentResults.acknowledge(c,"8");EnrollmentResults.requirements(p,"8","扫码进群并填写问卷");
            check(EnrollmentResults.get(p,"8").optLong("ack_at")>0,"unchanged follow-up requirement repeatedly reopened acknowledgement");
            java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
            EnrollmentResults.requirements(p,"8","新增报名表");
            EnrollmentResults.publisher=(topic,title,body)->{entered.countDown();try{release.await(2,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException ignored){}return true;};
            EnrollmentResults.pump(c);check(entered.await(2,java.util.concurrent.TimeUnit.SECONDS),"delayed publisher never started");
            EnrollmentResults.requirements(p,"8","更新后的报名表");release.countDown();waitRemote();
            check(EnrollmentResults.get(p,"8").optLong("remote_accepted_at")==0,"older delivery falsely acknowledged updated follow-up text");
            EnrollmentResults.publisher=(topic,title,body)->true;EnrollmentResults.pump(c);waitRemote();
            check(EnrollmentResults.get(p,"8").optLong("remote_accepted_at")>0,"updated follow-up was never retried");
            ledger.cancelled("8");int sentBeforeCancel=posted.get();EnrollmentResults.pump(c);
            check(EnrollmentResults.get(p,"8").optBoolean("inactive")&&EnrollmentResults.unread(p)==0&&sentBeforeCancel==posted.get(),"cancelled activity kept reminding or appeared unread");
            notificationChecks(c,p);
            sharing(c,p);
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            VerificationRunner.FakePortal api=new VerificationRunner.FakePortal();api.ext.put("sfbm",true);
            VerificationRunner.Harness h=new VerificationRunner.Harness(c,api);h.inspect("1");
            check(api.submits==0&&"existing".equals(EnrollmentResults.get(p,"1").optString("source")),"manual registration claimed as assistant submission");
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            api=new VerificationRunner.FakePortal();h=new VerificationRunner.Harness(c,api);h.discoverPage(1);
            check(api.submits==1&&"automatic".equals(EnrollmentResults.get(p,"1").optString("source")),"full-list discovery did not submit a missing-bucket activity");
            check(EnrollmentResults.get(p,"1").optLong("submit_started_at")>0,"submission audit was lost after confirmation");
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).putBoolean("watch_only",true).commit();
            api=new VerificationRunner.FakePortal();h=new VerificationRunner.Harness(c,api);h.discoverPage(1);
            check(api.submits==0,"full-list discovery bypassed explicit watch-only setting");
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            api=new VerificationRunner.FakePortal();api.ext.getJSONObject("hd").put("hdjj","报名费20元");
            h=new VerificationRunner.Harness(c,api);h.inspect("1");
            check(api.submits==0&&p.getString("activity_status_1","").contains("费用"),"free-only scope submitted a paid activity");
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            api=new VerificationRunner.FakePortal();api.ext.put("bmrs",10);h=new VerificationRunner.Harness(c,api);h.inspect("1");
            check(p.getBoolean("full_wait_1",false)&&p.getLong("retry_at_1",0)>System.currentTimeMillis(),"full candidate did not get capacity backoff");
            h.applyListHint(new JSONObject().put("zmrs",10).put("hdbmrs",9),"1");api.ext.put("bmrs",9);h.inspect("1");
            check(api.submits==1,"fresh list showing a slot did not override capacity backoff");
            p.edit().putLong("retry_at_2",Long.MAX_VALUE).commit();h.applyListHint(new JSONObject().put("zmrs",10).put("hdbmrs",9),"2");
            check(p.getLong("retry_at_2",0)==Long.MAX_VALUE,"fresh list bypassed non-capacity backoff");
            audit(c,p);
            preheat(c,p);
            recovery(c,p);
            // Test local inference without distributing school screenshots.
            android.graphics.Bitmap sample=android.graphics.Bitmap.createBitmap(120,42,android.graphics.Bitmap.Config.ARGB_8888);
            try {
                sample.eraseColor(android.graphics.Color.WHITE);
                android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                ink.setTextSize(32);
                new android.graphics.Canvas(sample).drawText("TEST",8,33,ink);
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                check(sample.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes),"synthetic OCR input");
                check(MobileCaptcha.recognize(c,bytes.toByteArray())!=null,"local OCR inference");
            } finally { sample.recycle(); }
        }finally{
            waitRemote();EnrollmentResults.local=savedLocal;EnrollmentResults.publisher=savedPublisher;ShareChannel.publisher=savedSharePublisher;
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
        }
        return n;
    }
    static void recovery(Context c,SharedPreferences p) throws Exception {
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",false)
                .putStringSet("optout_ids",new HashSet<>(Arrays.asList("2731")))
                .putStringSet("closed_ids",new HashSet<>(Arrays.asList("2753")))
                .putBoolean("share_enabled",true).putString("share_topic","qa-share")
                .putBoolean("remote_push_enabled",true).putString("ntfy_topic","qa-owner").commit();
        class Portal implements EnrollmentRecovery.Portal {
            boolean logged=true,cancel=false;int pages,details;
            public boolean loggedIn(){return logged;}
            public JSONObject page(int page)throws Exception {
                pages++;JSONArray rows=new JSONArray();
                for(int id:page==1?new int[]{31,32,33,37,38}:new int[]{31,34,35,39})rows.put(new JSONObject().put("id",""+id).put("sfbm",id!=32).put("hdjssj",id==37?"2000-01-01 00:00:00":"2099-01-01 12:00:00"));
                return new JSONObject().put("totalPages",2).put("data",rows);
            }
            public JSONObject detail(String id)throws Exception {
                details++;if(cancel)EnrollmentRecovery.cancel();
                return new JSONObject().put("extend",new JSONObject().put("sfbm",!id.equals("33"))
                    .put("hdbm",new JSONObject().put("bmsj","2026-10-30T00:00:01.000+00:00"))
                    .put("hd",new JSONObject().put("id",id.equals("39")?"40":id).put("mc","Recovered "+id).put("hdkssj","2099-01-01 10:00:00").put("hdjssj",id.equals("38")?"2000-01-01 00:00:00":"2099-01-01 12:00:00")));
            }
        }
        java.util.concurrent.atomic.AtomicInteger posts=new java.util.concurrent.atomic.AtomicInteger();
        EnrollmentResults.local=(context,id,result)->{posts.incrementAndGet();return true;};
        EnrollmentResults.publisher=(topic,title,message)->{posts.incrementAndGet();return true;};
        ShareChannel.publisher=(topic,title,message)->{posts.incrementAndGet();return true;};
        Portal portal=new Portal();int count=EnrollmentRecovery.sync(p,portal,(page,pages,n)->{},()->true);
        check(count==3&&portal.pages==2&&portal.details==6,"read-only restoration missed pages, duplicates or detail confirmation");
        check(new GrabLedger(p).ids("booked_ids").equals(new HashSet<>(Arrays.asList("31","34","35"))),"restoration accepted a list-only or unenrolled row");
        check(!p.getBoolean("auto_revive",true)&&new GrabLedger(p).ids("optout_ids").contains("2731")&&new GrabLedger(p).ids("closed_ids").contains("2753"),"restoration changed pause or exclusion settings");
        JSONObject record=EnrollmentResults.get(p,"31");
        check(record.optLong("registered_at")==java.time.Instant.parse("2026-10-30T00:00:01Z").toEpochMilli(),"school registration time was lost or replaced by recovery time");
        check(EnrollmentResults.enrollmentTime(record).contains("2026-10-30 08:00:01")&&EnrollmentResults.enrollmentTime(new JSONObject().put("source","restored").put("at",1)).contains("原始时间未恢复"),"registration time used the wrong timezone or fabricated a restored timestamp");
        check(EnrollmentResults.registeredAt(new JSONObject().put("hdbm",new JSONObject().put("bmsj","invalid")))==0,"invalid registration time was accepted");
        EnrollmentResults.registration(p,"31",new JSONObject().put("hdbm",new JSONObject().put("bmsj","2026-10-30T00:00:02.000+00:00")));
        check(EnrollmentResults.quietRecovery(EnrollmentResults.get(p,"31"))&&EnrollmentResults.get(p,"31").optLong("ack_at")==0,"audit timestamp enrichment replayed or acknowledged an old notification");

        check("restored".equals(record.optString("source"))&&record.optLong("submit_started_at")==0,"restoration fabricated a submission source");
        EnrollmentResults.pump(c);waitRemote();
        check(posts.get()==0&&record.optLong("ack_at")==0&&record.optInt("local_post_count")==0&&record.optInt("remote_attempts")==0&&record.optInt("share_attempts")==0,"restoration replayed notifications or fabricated delivery evidence");
        EnrollmentResults.acknowledge(c,"31");
        new GrabLedger(p).booked("36",new JSONObject().put("title","Known").put("source","automatic").put("end","2000-01-01 00:00:00").toString());
        EnrollmentResults.acknowledge(c,"36");
        EnrollmentResults.revise(p,"36",new JSONObject().put("description","签到、签退后获得0.5积分"));
        check(EnrollmentResults.get(p,"36").optLong("ack_at")>0,"adding a missing introduction replayed an old reminder");
        String intro=EnrollmentResults.description("<p>签到、签退后获得<strong>0.5积分</strong></p><img src=\"https://school.invalid/qr.png\">");
        check(intro.contains("签到、签退")&&intro.contains("0.5积分")&&intro.contains("原图")&&!intro.contains("<strong>"),"school introduction lost attendance, credits or image context");
        EnrollmentRecovery.sync(p,portal,(page,pages,n)->{},()->true);
        check(EnrollmentResults.get(p,"31").optLong("ack_at")>0&&"automatic".equals(EnrollmentResults.get(p,"36").optString("source")),"repeat sync erased a receipt or existing attribution");
        EnrollmentResults.requirements(p,"31","新增后续要求");EnrollmentResults.pump(c);waitRemote();
        check(posts.get()==3&&!EnrollmentResults.quietRecovery(EnrollmentResults.get(p,"31")),"restored record suppressed later real changes");
        portal.logged=false;int calls=portal.pages;boolean denied=false;
        try{EnrollmentRecovery.sync(p,portal,(page,pages,n)->{},()->true);}catch(java.io.IOException e){denied="session_expired".equals(e.getMessage());}
        check(denied&&portal.pages==calls,"unauthenticated restoration performed reads");
        portal.logged=true;portal.cancel=true;long generation=EnrollmentRecovery.GENERATION.get();boolean stopped=false;
        try{EnrollmentRecovery.sync(p,portal,(page,pages,n)->{},()->EnrollmentRecovery.GENERATION.get()==generation);}catch(java.io.IOException e){stopped="cancelled".equals(e.getMessage());}
        check(stopped,"paused restoration ignored cancellation during detail fetch");
    }
    static void sharing(Context c,SharedPreferences p) throws Exception {
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).putString("ntfy_topic","owner-private").commit();
        java.util.concurrent.atomic.AtomicInteger shared=new java.util.concurrent.atomic.AtomicInteger(),owner=new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<String> destination=new java.util.concurrent.atomic.AtomicReference<>(),body=new java.util.concurrent.atomic.AtomicReference<>();
        EnrollmentResults.publisher=(topic,title,message)->{owner.incrementAndGet();return true;};
        ShareChannel.publisher=(topic,title,message)->{shared.incrementAndGet();destination.set(topic);body.set(message);return true;};
        JSONObject record=new JSONObject().put("title","分享测试活动").put("source","existing").put("start","2099-01-01 09:00:00").put("end","2099-01-01 11:00:00").put("place","教学楼")
                .put("cas_user","DO_NOT_SHARE_ACCOUNT").put("password","DO_NOT_SHARE_PASSWORD").put("cookie","DO_NOT_SHARE_COOKIE");
        GrabLedger ledger=new GrabLedger(p);ledger.booked("18",record.toString());EnrollmentResults.acknowledge(c,"18");
        EnrollmentResults.pump(c);waitRemote();check(shared.get()==0,"classmate sharing was enabled without opt-in");
        String topic=ShareChannel.enable(c);
        check(topic.matches("jxda-share-[a-f0-9]{32}")&&!topic.equals(p.getString("ntfy_topic","")),"classmate feed reused owner's private channel");
        check(topic.equals(ShareChannel.enable(c)),"opening sharing instructions unexpectedly changed the subscription");
        EnrollmentResults.pump(c);waitRemote();
        check(shared.get()==1&&topic.equals(destination.get())&&owner.get()==0,"owner acknowledgement or owner remote toggle blocked independent sharing");
        check(body.get().contains("分享测试活动")&&body.get().contains("教学楼")&&body.get().contains("没有为收件人报名")&&!body.get().contains("DO_NOT_SHARE"),"share message leaked extra record fields or implied recipient enrollment");
        check(body.get().contains("/dekt/wx/index#/hd-detail?hdId=18")&&!body.get().contains("/mobile/detail"),"classmate link opened the JSON API instead of the school activity page");
        check(EnrollmentResults.get(p,"18").optLong("share_accepted_at")>0&&EnrollmentResults.get(p,"18").optLong("ack_at")>0,"sharing changed owner's acknowledgement");
        EnrollmentResults.pump(c);waitRemote();check(shared.get()==1,"same result was repeatedly shared");
        EnrollmentResults.requirements(p,"18","填写报名问卷");EnrollmentResults.pump(c);waitRemote();
        check(shared.get()==2&&body.get().contains("填写报名问卷"),"new follow-up instructions were not shared");
        p.edit().putBoolean("share_enabled",false).commit();EnrollmentResults.requirements(p,"18","更新后的问卷");EnrollmentResults.pump(c);waitRemote();
        check(shared.get()==2,"disabled sharing kept sending");
        p.edit().putBoolean("share_enabled",true).commit();ShareChannel.publisher=(t,h,b)->{shared.incrementAndGet();return false;};
        EnrollmentResults.pump(c);waitRemote();JSONObject result=EnrollmentResults.get(p,"18");
        check(result.optLong("share_accepted_at")==0&&result.optInt("share_attempts")==1&&result.optLong("share_failed_at")>0,"share failure was marked delivered");
        EnrollmentResults.pump(c);waitRemote();check(shared.get()==3,"failed sharing retried without backoff");
        result.put("next_share_at",0);p.edit().putString(EnrollmentResults.PREFIX+"18",result.toString()).commit();
        ShareChannel.publisher=(t,h,b)->{shared.incrementAndGet();return true;};EnrollmentResults.pump(c);waitRemote();
        check(shared.get()==4&&EnrollmentResults.get(p,"18").optInt("share_attempts")==2&&EnrollmentResults.get(p,"18").optLong("share_accepted_at")>0,"failed sharing did not recover");
        ledger.booked("19",record.toString());ledger.cancelled("19");
        ledger.booked("20",new JSONObject(record.toString()).put("source","test").toString());
        ledger.booked("21",new JSONObject(record.toString()).put("end","2000-01-01 00:00:00").toString());
        EnrollmentResults.pump(c);waitRemote();check(shared.get()==4,"cancelled, test or ended activity was shared");
        java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        ledger.booked("22",record.toString());ShareChannel.publisher=(t,h,b)->{entered.countDown();try{release.await(2,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException ignored){}return true;};
        EnrollmentResults.pump(c);check(entered.await(2,java.util.concurrent.TimeUnit.SECONDS),"delayed share never started");
        ledger.cancelled("22");release.countDown();waitRemote();
        check(EnrollmentResults.get(p,"22").optBoolean("inactive")&&EnrollmentResults.get(p,"22").optLong("share_accepted_at")==0,"late share callback overwrote cancellation");
    }
    static void audit(Context c,SharedPreferences p) throws Exception {
        for(Object quota:Arrays.asList(JSONObject.NULL,"unknown",-1)) {
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            VerificationRunner.FakePortal api=new VerificationRunner.FakePortal();api.ext.getJSONObject("hd").put("zmrs",quota);
            new VerificationRunner.Harness(c,api).inspect("1");check(api.submits==0,"unknown or invalid quota was treated as unlimited");
        }
        for(Object code:Arrays.asList(JSONObject.NULL,"unknown",4294967296L)) {
            try{MobileApi.requireOk(new JSONObject().put("code",code),"qa");throw new AssertionError("invalid response accepted");}catch(java.io.IOException expected){n++;}
        }
        for(String missing:Arrays.asList("kcyxy","kcynj","ended")) {
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            VerificationRunner.FakePortal candidate=new VerificationRunner.FakePortal();
            if("ended".equals(missing))candidate.ext.getJSONObject("hd").put("hdjssj","2000-01-01 00:00:00");else candidate.ext.getJSONObject("hd").remove(missing);
            new VerificationRunner.Harness(c,candidate).inspect("1");check(candidate.submits==0,"missing eligibility or ended event was submitted");
        }
        try{MobileApi.requireOk(new JSONObject(),"qa");throw new AssertionError("missing code accepted");}catch(java.io.IOException expected){n++;}
        check(MobileApi.requireOk(new JSONObject().put("code",0),"qa").getInt("code")==0,"valid platform response rejected");
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).putStringSet("watch_ids",new HashSet<>(Arrays.asList("9"))).commit();
        List<String> order=new ArrayList<>();VerificationRunner.Harness[] holder=new VerificationRunner.Harness[1];
        VerificationRunner.FakePortal api=new VerificationRunner.FakePortal(){
            @Override public JSONObject search(String bucket,int page,int size)throws Exception{return new JSONObject().put("data",new JSONArray().put(new JSONObject().put("id","1")).put(new JSONObject().put("id","2")));}
            @Override public JSONObject detail(String id)throws Exception {order.add(id);if("1".equals(id))holder[0].nextScan=0;return super.detail(id);}
        };
        api.ext.put("bmrs",10);holder[0]=new VerificationRunner.Harness(c,api);holder[0].discoverPage(1);
        check(order.equals(Arrays.asList("9","1","9","2")),"bulk discovery postponed due watched activities until its whole batch completed");
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
        VerificationRunner.FakePortal opening=new VerificationRunner.FakePortal();opening.ext.put("inTime",false);
        opening.ext.getJSONObject("hd").put("bmkssj",java.time.Instant.ofEpochMilli(MobileApi.serverNow()-5000).atOffset(java.time.ZoneOffset.ofHours(8)).toString());
        VerificationRunner.Harness waiting=new VerificationRunner.Harness(c,opening);waiting.inspect("1");
        check(waiting.pendingOpen.containsKey("1")&&p.getLong("retry_at_1",0)<=System.currentTimeMillis(),"just-opened activity was delayed by a minute when the platform flag lagged");
        opening.ext.put("inTime",true);waiting.inspect("1");check(opening.submits==1,"opening flag change never resumed enrollment");
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).putStringSet("watch_ids",new HashSet<>(Arrays.asList("1"))).commit();
        VerificationRunner.FakePortal closed=new VerificationRunner.FakePortal();closed.ext.getJSONObject("hd").put("bmjssj","2000-01-01 00:00:00");
        VerificationRunner.Harness closedWatch=new VerificationRunner.Harness(c,closed);closedWatch.inspect("1");
        check(closedWatch.alerts==1&&closed.submits==0&&new GrabLedger(p).ids("closed_ids").contains("1")&&!new GrabLedger(p).ids("watch_ids").contains("1"),"closed watch remained active");
        p.edit().putLong("retry_at_1",0).commit();closedWatch.inspect("1");check(closedWatch.alerts==1,"unchanged deadline repeatedly alerted");
        long oldCheck=System.currentTimeMillis()-120_000,oldRetry=oldCheck+3600_000;
        p.edit().putStringSet("watch_ids",new HashSet<>(Arrays.asList("1","2")))
                .putString("activity_status_1","报名已截止").putLong("activity_checked_1",oldCheck).putLong("retry_at_1",oldRetry)
                .putString("activity_status_2","提交结果待核对").putLong("retry_at_2",oldRetry)
                .putString("activity_status_3","报名已截止").putLong("retry_at_3",oldRetry).commit();
        GrabService.retireClosedWatches(p);
        check(!p.contains("retry_at_1")&&!new GrabLedger(p).ids("watch_ids").contains("1"),"upgrade preserved an old closed watch");
        check(p.getLong("retry_at_2",0)==oldRetry&&p.getLong("retry_at_3",0)==oldRetry,"closed-watch migration changed unrelated backoff");
        closedWatch.api=new VerificationRunner.FakePortal(){@Override public JSONObject detail(String id){throw new AssertionError("retired event was fetched again");}};
        closedWatch.inspect("1");check(!new GrabLedger(p).claim("1"),"retired event still permitted a submission claim");
        new GrabLedger(p).setWatches(new HashSet<>(Arrays.asList("1","2")));
        check(!new GrabLedger(p).ids("closed_ids").contains("1"),"explicit re-add could not request a fresh platform check");
        p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
        JSONObject record=new JSONObject().put("title","旧标题").put("place","旧地点").put("start","2099-01-01 09:00:00").put("end","2099-01-01 11:00:00").put("source","existing").put("credit",1).put("requirements","扫码填问卷");
        new GrabLedger(p).booked("30",record.toString());EnrollmentResults.acknowledge(c,"30");
        JSONObject result=EnrollmentResults.get(p,"30");result.put("local_posted_at",1).put("remote_accepted_at",1);p.edit().putString(EnrollmentResults.PREFIX+"30",result.toString()).commit();
        JSONObject hd=new JSONObject().put("mc","新标题").put("hddd","新地点").put("hdkssj","2099-01-02 09:00:00").put("hdjssj","2099-01-02 11:00:00").put("xs",1).put("hdjj","活动介绍");
        EnrollmentResults.refresh(p,"30",hd);result=EnrollmentResults.get(p,"30");
        check(result.optLong("ack_at")==0&&result.optLong("local_posted_at")==0&&result.optLong("remote_accepted_at")==0,"updated event reused stale delivery or read receipts");
        check(result.optString("requirements").isEmpty()&&result.optString("place").equals("新地点")&&new JSONObject(p.getString("booked_30","{}")).optString("start").equals("2099-01-02 09:00:00"),"updated event time/place or removed follow-up was lost");
        EnrollmentResults.acknowledge(c,"30");int revision=result.optInt("revision");EnrollmentResults.refresh(p,"30",hd);
        check(EnrollmentResults.get(p,"30").optInt("revision")==revision&&EnrollmentResults.get(p,"30").optLong("ack_at")>0,"unchanged metadata or numeric representation caused repeated reminders");
        check(SecretStore.save(c,"offline-qa-only")&&SecretStore.load(c).equals("offline-qa-only")&&!p.getString(SecretStore.PREF_KEY,"").contains("offline-qa-only")&&!p.contains("cas_password"),"credential persistence failed or retained cleartext");
    }
    static void preheat(Context c,SharedPreferences p) throws Exception {
        PreheatWatch.Local saved=PreheatWatch.local;long skew=MobileApi.serverSkewMillis;
        try {
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            java.util.concurrent.atomic.AtomicInteger notices=new java.util.concurrent.atomic.AtomicInteger();
            PreheatWatch.local=(context,id,r)->notices.incrementAndGet()>1;
            long begin=MobileApi.serverNow()+3*86400_000L;
            VerificationRunner.FakePortal future=new VerificationRunner.FakePortal();
            future.ext.getJSONObject("hd").put("bmkssj",java.time.Instant.ofEpochMilli(begin).toString()).put("bmjssj",java.time.Instant.ofEpochMilli(begin+86400_000).toString());
            VerificationRunner.Harness h=new VerificationRunner.Harness(c,future);h.inspect("1");
            check(future.submits==0&&h.pendingOpen.get("1")==begin&&new GrabLedger(p).ids("auto_watch_ids").contains("1"),"future activity beyond 48 hours was missed or submitted before opening");
            check(PreheatWatch.get(p,"1").optLong("notice_posted_at")==0&&PreheatWatch.get(p,"1").optInt("notice_attempts")==1,"blocked advance notice fabricated delivery");
            JSONObject record=PreheatWatch.get(p,"1");record.put("notice_retry_at",0);p.edit().putString(PreheatWatch.PREFIX+"1",record.toString()).commit();
            PreheatWatch.pump(c);PreheatWatch.pump(c);h.inspect("1");
            check(notices.get()==2&&PreheatWatch.get(p,"1").optLong("notice_posted_at")>0,"advance notice retry failed or unchanged event spammed notices");
            PreheatWatch.acknowledge(c,"1");PreheatWatch.pump(c);
            check(PreheatWatch.get(p,"1").optLong("notice_ack_at")>0&&PreheatWatch.active(p).size()==1&&notices.get()==2,"acknowledging an advance notice stopped monitoring or reposted it");
            int revision=PreheatWatch.get(p,"1").optInt("revision");begin+=60_000;
            future.ext.getJSONObject("hd").put("bmkssj",java.time.Instant.ofEpochMilli(begin).toString());h.inspect("1");
            check(PreheatWatch.get(p,"1").optInt("revision")==revision+1&&notices.get()==3&&h.pendingOpen.get("1")==begin,"changed opening time did not update schedule and notice");
            JSONObject persisted=new JSONObject(p.getString("pending_1","{}"));
            VerificationRunner.Harness restarted=new VerificationRunner.Harness(c,future);restarted.pendingOpen.put("1",persisted.getLong("begin"));
            check(PreheatWatch.active(p).size()==1&&persisted.getLong("begin")==begin,"future opening was not durable across a new coordinator");
            MobileApi.serverSkewMillis=begin-System.currentTimeMillis()-5000;
            check(restarted.openingSoon(10_000),"near opening did not preempt background work");
            restarted.priorityChecks();check(future.submits==0,"priority queue submitted before opening");
            MobileApi.serverSkewMillis=begin-System.currentTimeMillis()+10;
            restarted.priorityChecks();
            check(future.submits==1&&new GrabLedger(p).ids("booked_ids").contains("1")&&PreheatWatch.active(p).isEmpty(),"due opening did not submit or remain in the result ledger");
            restarted.priorityChecks();check(future.submits==1,"opening was submitted twice");
            MobileApi.serverSkewMillis=skew;
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
            List<Integer> pages=new ArrayList<>();
            VerificationRunner.FakePortal allPages=new VerificationRunner.FakePortal(){
                @Override public JSONObject search(String bucket,int page,int size)throws Exception{pages.add(page);return new JSONObject().put("totalPages",7).put("data",new JSONArray().put(new JSONObject().put("id","90").put("bmjssj","2000-01-01 00:00:00")));}
                @Override public JSONObject detail(String id){throw new AssertionError("closed list item was fetched");}
            };
            h=new VerificationRunner.Harness(c,allPages);h.fullScanStep();
            check(pages.equals(Arrays.asList(1,2,3))&&p.getInt("full_scan_page",0)==4,"full sweep did not persist its pagination progress");
            restarted=new VerificationRunner.Harness(c,allPages);restarted.fullScanStep();restarted.fullScanStep();
            check(pages.equals(Arrays.asList(1,2,3,4,5,6,7))&&p.getLong("full_scan_completed_at",0)>0,"full sweep missed older pages after coordinator restart");
            restarted.fullScanStep();check(pages.size()==7,"completed full sweep ignored its refresh interval");
            p.edit().putLong("full_scan_next_at",0).commit();restarted.pendingOpen.put("80",MobileApi.serverNow()+5000);restarted.fullScanStep();
            check(pages.size()==7,"bulk pagination blocked an imminent opening");
            for(String invalid:Arrays.asList("fee","eligibility","optout")) {
                p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",true).commit();
                future=new VerificationRunner.FakePortal();future.ext.getJSONObject("hd").put("bmkssj",java.time.Instant.ofEpochMilli(MobileApi.serverNow()+86400_000).toString());
                if("fee".equals(invalid))future.ext.getJSONObject("hd").put("hdjj","报名费20元");
                if("eligibility".equals(invalid))future.ext.getJSONObject("hd").remove("kcynj");
                if("optout".equals(invalid))p.edit().putStringSet("optout_ids",new HashSet<>(Arrays.asList("1"))).commit();
                new VerificationRunner.Harness(c,future).inspect("1");check(PreheatWatch.active(p).isEmpty()&&future.submits==0,"invalid future event entered automatic watch: "+invalid);
            }
        } finally {
            MobileApi.serverSkewMillis=skew;ReviveReceiver.cancelAll(c);PreheatWatch.local=saved;
        }
    }
}
