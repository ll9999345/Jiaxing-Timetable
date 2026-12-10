package cn.local.jxda.assistant;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;

/** App-private SQLite; account/event hashes and fixed codes only. No credentials or page snapshots. */
public final class EnrollmentStore extends SQLiteOpenHelper implements EnrollmentEngine.Ledger {
    public EnrollmentStore(Context context){super(context,"enrollment_state.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE binding (id INTEGER PRIMARY KEY CHECK(id=1), account TEXT NOT NULL)");
        db.execSQL("CREATE TABLE attempts (account TEXT NOT NULL,event TEXT NOT NULL,state TEXT NOT NULL,checks INTEGER NOT NULL,next_at INTEGER NOT NULL,PRIMARY KEY(account,event))");
        db.execSQL("CREATE TABLE audit (id INTEGER PRIMARY KEY AUTOINCREMENT,at INTEGER NOT NULL,account TEXT NOT NULL,event TEXT NOT NULL,code TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){throw new IllegalStateException("state_migration_required");}
    public boolean bindAccount(String account){
        requireKey(account);SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            ContentValues values=new ContentValues();values.put("id",1);values.put("account",account);db.insertWithOnConflict("binding",null,values,SQLiteDatabase.CONFLICT_IGNORE);
            boolean match;try(Cursor c=db.rawQuery("SELECT account FROM binding WHERE id=1",null)){match=c.moveToFirst()&&account.equals(c.getString(0));}
            db.setTransactionSuccessful();return match;
        }finally{db.endTransaction();}
    }
    public EnrollmentEngine.Record read(String account,String event){
        requireKey(account);requireKey(event);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT state,checks,next_at FROM attempts WHERE account=? AND event=?",new String[]{account,event})){
            return c.moveToFirst()?new EnrollmentEngine.Record(EnrollmentEngine.State.valueOf(c.getString(0)),c.getInt(1),c.getLong(2)):null;
        }
    }
    public boolean claim(String account,String event,long nextAt){
        requireKey(account);requireKey(event);ContentValues v=values(account,event,new EnrollmentEngine.Record(EnrollmentEngine.State.SUBMITTING,0,nextAt));
        return getWritableDatabase().insertWithOnConflict("attempts",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
    }
    public void finish(String account,String event,EnrollmentEngine.Record record){
        requireKey(account);requireKey(event);
        int count=getWritableDatabase().update("attempts",values(account,event,record),"account=? AND event=?",new String[]{account,event});
        if(count!=1)throw new IllegalStateException("claim_missing");
    }
    public void audit(String account,String event,String code){
        requireKey(account);requireKey(event);if(code==null||!code.matches("[A-Za-z_]{1,40}"))throw new IllegalArgumentException("invalid_audit_code");
        ContentValues v=new ContentValues();v.put("at",System.currentTimeMillis());v.put("account",account);v.put("event",event);v.put("code",code);
        SQLiteDatabase db=getWritableDatabase();db.insertOrThrow("audit",null,v);
        db.execSQL("DELETE FROM audit WHERE id NOT IN (SELECT id FROM audit ORDER BY id DESC LIMIT 500)");
    }
    private static ContentValues values(String a,String e,EnrollmentEngine.Record r){
        ContentValues v=new ContentValues();v.put("account",a);v.put("event",e);v.put("state",r.state.name());v.put("checks",r.checks);v.put("next_at",r.nextCheckAt);return v;
    }
    private static void requireKey(String key){if(!EnrollmentEngine.validKey(key))throw new IllegalArgumentException("hash_required");}
}
