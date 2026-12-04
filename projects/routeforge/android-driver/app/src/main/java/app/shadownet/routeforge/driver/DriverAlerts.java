package app.shadownet.routeforge.driver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Android owns offer presentation. A repeating ringtone is used only while a
 * current offer is available to an on-duty rider. Android notification,
 * volume, mute and Do Not Disturb settings remain authoritative.
 */
final class DriverAlerts {
 static final String OFFERS="delivery-offers-v3", ASSIGNMENTS="delivery-assignments-v1", UPDATES="platform-updates-v1";
 private static final Handler TONE_HANDLER=new Handler(Looper.getMainLooper());
 private static MediaPlayer offerTone;
 private static boolean tonePreparing=false;
 private static long offerToneDeadlineElapsed=0;
 private static final Runnable STOP_OFFER_TONE=DriverAlerts::stopOfferToneNow;

 static void channels(Context c){
  NotificationManager manager=c.getSystemService(NotificationManager.class);
  manager.createNotificationChannel(new NotificationChannel(UPDATES,"RouteForge service updates",NotificationManager.IMPORTANCE_DEFAULT));
  for(String id:new String[]{OFFERS,ASSIGNMENTS}){
   NotificationChannel channel=new NotificationChannel(id,id.equals(OFFERS)?"New delivery offers":"Assigned deliveries",NotificationManager.IMPORTANCE_HIGH);
   channel.setDescription(id.equals(OFFERS)
    ?"Repeating offer alert tone, vibration and a lock-screen notice during the 30-second claim window. Mute or change this channel in Android settings."
    :"A delivery has been assigned to this rider, including automatic assignments.");
   channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
   channel.enableVibration(true);
   channel.setVibrationPattern(new long[]{0,280,140,280,180,420});
   channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
   manager.createNotificationChannel(channel);
  }
 }
 static JSONObject status(Context c)throws Exception{
  NotificationManager manager=c.getSystemService(NotificationManager.class);
  AudioManager audio=c.getSystemService(AudioManager.class);
  boolean enabled=manager.areNotificationsEnabled(),volume=audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)>0&&audio.getRingerMode()==AudioManager.RINGER_MODE_NORMAL;
  JSONObject result=new JSONObject().put("enabled",enabled).put("volumeOn",volume);
  for(String id:new String[]{OFFERS,ASSIGNMENTS}){
   NotificationChannel channel=manager.getNotificationChannel(id);
   String name=id.equals(OFFERS)?"offers":"assignments";
   result.put(name+"Enabled",enabled&&channel!=null&&channel.getImportance()>NotificationManager.IMPORTANCE_NONE);
   result.put(name+"Sound",enabled&&volume&&channel!=null&&channel.getSound()!=null&&channel.getImportance()>=NotificationManager.IMPORTANCE_DEFAULT);
   result.put(name+"Popup",enabled&&channel!=null&&channel.getImportance()>=NotificationManager.IMPORTANCE_HIGH);
  }
  return result;
 }
 private static boolean enabled(NotificationManager manager,String channel){
  NotificationChannel ch=manager.getNotificationChannel(channel);
  return manager.areNotificationsEnabled()&&ch!=null&&ch.getImportance()>NotificationManager.IMPORTANCE_NONE;
 }
 private static boolean offerToneAllowed(Context c,boolean requireRiderAvailability){
  NotificationManager manager=c.getSystemService(NotificationManager.class);
  AudioManager audio=c.getSystemService(AudioManager.class);
  NotificationChannel channel=manager.getNotificationChannel(OFFERS);
  boolean notificationsAllowed=enabled(manager,OFFERS)
   &&channel!=null&&channel.getSound()!=null
   &&channel.getImportance()>=NotificationManager.IMPORTANCE_DEFAULT
   &&audio.getRingerMode()==AudioManager.RINGER_MODE_NORMAL
   &&audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)>0;
  // AudioAttributes.USAGE_NOTIFICATION plus the channel sound lets Android apply
  // the rider's ringer, notification-channel and Do Not Disturb policy.
  if(!notificationsAllowed)return false;
  return !requireRiderAvailability||(TrackingService.running&&Session.prefs(c).getBoolean("duty",false)&&DriverApi.gpsEnabled(c)&&!DriverApi.hasActive(c));
 }
 private static void stopOfferToneNow(){
  TONE_HANDLER.removeCallbacks(STOP_OFFER_TONE);
  offerToneDeadlineElapsed=0;
  tonePreparing=false;
  MediaPlayer player=offerTone;offerTone=null;
  if(player!=null){
   try{if(player.isPlaying())player.stop();}catch(Exception ignored){}
   try{player.release();}catch(Exception ignored){}
  }
 }
 static void stopOfferTone(Context c){TONE_HANDLER.post(DriverAlerts::stopOfferToneNow);}
 private static void syncOfferTone(Context c,long remainingMs,boolean requireRiderAvailability){
  if(remainingMs<=0){stopOfferTone(c);return;}
  long bounded=Math.min(30000,remainingMs);
  TONE_HANDLER.post(()->{
   if(!offerToneAllowed(c,requireRiderAvailability)){stopOfferToneNow();return;}
   offerToneDeadlineElapsed=SystemClock.elapsedRealtime()+bounded;
   TONE_HANDLER.removeCallbacks(STOP_OFFER_TONE);
   TONE_HANDLER.postDelayed(STOP_OFFER_TONE,bounded+120);
   if(offerTone!=null||tonePreparing)return;
   NotificationChannel offerChannel=c.getSystemService(NotificationManager.class).getNotificationChannel(OFFERS);
   // Loop the exact sound the rider selected for this notification channel.
   Uri ringtone=offerChannel==null?null:offerChannel.getSound();
   if(ringtone==null){
    Session.prefs(c).edit().putString("alerts_error","Android has no available ringtone for delivery offers. Check your phone's sound settings.").apply();
    return;
   }
   try{
    MediaPlayer player=new MediaPlayer();
    offerTone=player;tonePreparing=true;
    player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
    player.setDataSource(c,ringtone);
    player.setLooping(true);
    player.setVolume(.82f,.82f);
    player.setOnPreparedListener(prepared->{
     tonePreparing=false;
     if(offerTone!=prepared||SystemClock.elapsedRealtime()>=offerToneDeadlineElapsed||!offerToneAllowed(c,requireRiderAvailability)){
      stopOfferToneNow();return;
     }
     try{prepared.start();}catch(Exception ignored){stopOfferToneNow();}
    });
    player.setOnErrorListener((failed,what,extra)->{if(offerTone==failed)stopOfferToneNow();return true;});
    player.prepareAsync();
   }catch(Exception error){
    stopOfferToneNow();
    Session.prefs(c).edit().putString("alerts_error","Android could not start the repeating offer tone. Check notification sound settings.").apply();
   }
  });
 }
 private static PendingIntent open(Context c,String id,String tab){
  return PendingIntent.getActivity(c,id.hashCode(),new Intent(c,MainActivity.class).setAction("delivery:"+id).putExtra("tab",tab).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
 }
 private static Notification.Builder base(Context c,String channel,String id,String tab){
  boolean offer=OFFERS.equals(channel);
  return new Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_route).setCategory(Notification.CATEGORY_EVENT)
   .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open(c,id,tab)).setOnlyAlertOnce(true)
   .setAutoCancel(!offer).setOngoing(offer);
 }
 static Notification offerNotificationForTest(Context c){
  Notification preview=new Notification.Builder(c,OFFERS).setSmallIcon(R.drawable.ic_route)
   .setCategory(Notification.CATEGORY_EVENT).setVisibility(Notification.VISIBILITY_PUBLIC)
   .setContentTitle("New RouteForge delivery")
   .setContentText("Open RouteForge to review the offer and live claim countdown.").build();
  return base(c,OFFERS,"instrumentation-offer","offers")
   .setContentTitle("Private delivery offer title")
   .setContentText("Open to claim · 17 seconds left")
   .setPublicVersion(preview).setWhen(System.currentTimeMillis()+17000)
   .setUsesChronometer(true).setChronometerCountDown(true).setTimeoutAfter(17000).build();
 }
 private static JSONArray ids(Context c){try{return new JSONArray(Session.prefs(c).getString("active_offer_alerts","[]"));}catch(Exception ignored){return new JSONArray();}}
 static void sync(Context c,JSONObject data){
  try{
   channels(c);
   NotificationManager manager=c.getSystemService(NotificationManager.class);
   JSONObject maintenance=data.optJSONObject("maintenance");
   boolean paused=maintenance!=null&&maintenance.optBoolean("paused",false);
   if(paused&&!Session.prefs(c).getBoolean("maintenance_notified",false)&&enabled(manager,UPDATES))
    manager.notify("platform-maintenance",81,base(c,UPDATES,"maintenance","home")
     .setContentTitle("RouteForge update in progress")
     .setContentText("Your current delivery, tracking and saved journeys remain available.").build());
   if(!paused)manager.cancel("platform-maintenance",81);
   Session.prefs(c).edit().putBoolean("maintenance_notified",paused).apply();

   JSONArray offers=data.optJSONArray("offers"),current=new JSONArray();
   String seen=Session.prefs(c).getString("notified","");
   long longestRemaining=0;
   boolean riderAvailable=TrackingService.running&&Session.prefs(c).getBoolean("duty",false)&&DriverApi.gpsEnabled(c)&&!DriverApi.hasActive(c);
   if(riderAvailable&&offers!=null)for(int i=0;i<offers.length();i++){
    JSONObject o=offers.getJSONObject(i);
    String id=o.getString("id");
    long remaining=o.optLong("offerDeadline")-data.optLong("serverTime");
    if(remaining<=0)continue;
    current.put(id);
    longestRemaining=Math.max(longestRemaining,remaining);
    if(seen.contains(id)||!enabled(manager,OFFERS))continue;
    Notification publicVersion=new Notification.Builder(c,OFFERS).setSmallIcon(R.drawable.ic_route)
     .setCategory(Notification.CATEGORY_EVENT).setVisibility(Notification.VISIBILITY_PUBLIC)
     .setContentTitle("New RouteForge delivery")
     .setContentText("Open RouteForge to review the offer and live claim countdown.").build();
    Notification offer=base(c,OFFERS,id,"offers")
     .setContentTitle("New delivery · "+o.optString("title"))
     .setContentText("Open to claim · "+Math.max(1,(remaining+999)/1000)+" seconds left")
     .setPublicVersion(publicVersion)
     .setWhen(System.currentTimeMillis()+remaining).setUsesChronometer(true).setChronometerCountDown(true)
     .setTimeoutAfter(remaining).setProgress(30000,(int)Math.min(30000,Math.max(0,30000-remaining)),false).build();
    manager.notify("offer:"+id,id.hashCode(),offer);
    seen+=","+id;
   }
   syncOfferTone(c,enabled(manager,OFFERS)?longestRemaining:0,true);
   JSONArray previous=ids(c);
   for(int i=0;i<previous.length();i++){
    String id=previous.getString(i);boolean found=false;
    for(int j=0;j<current.length();j++)if(id.equals(current.getString(j)))found=true;
    if(!found)manager.cancel("offer:"+id,id.hashCode());
   }
   if(seen.length()>4000)seen=seen.substring(seen.length()-3000);

   JSONObject assignment=data.optJSONObject("assignment");String active="";
   if(assignment!=null){
    JSONArray stops=assignment.optJSONArray("stops");
    if(stops!=null)for(int i=0;i<stops.length();i++)if(stops.getJSONObject(i).isNull("deliveredAt")){active=assignment.optString("id");break;}
   }
   String old=Session.prefs(c).getString("active_assignment_alert","");
   if(!old.isEmpty()&&!old.equals(active))manager.cancel("assignment:"+old,old.hashCode());
   if(!active.isEmpty()&&!active.equals(Session.prefs(c).getString("notified_assignment",""))&&enabled(manager,ASSIGNMENTS)){
    manager.notify("assignment:"+active,active.hashCode(),base(c,ASSIGNMENTS,active,"home")
     .setContentTitle("Delivery assigned to you")
     .setContentText(assignment.optString("name")+" · Open your active ride and destination")
     .setStyle(new Notification.BigTextStyle().bigText("Your office assigned "+assignment.optString("name")+". Open RouteForge to view collection, delivery, navigation and payment controls.")).build());
    Session.prefs(c).edit().putString("notified_assignment",active).apply();
   }
   Session.prefs(c).edit().putString("active_offer_alerts",current.toString())
    .putString("active_assignment_alert",active).putString("notified",seen).putString("alerts_error","").apply();
  }catch(Exception ignored){
   stopOfferTone(c);
   Session.prefs(c).edit().putString("alerts_error","Android could not show a delivery alert. Open alert settings; the in-app delivery card remains available.").apply();
  }
 }
 static void test(Context c){
  channels(c);NotificationManager manager=c.getSystemService(NotificationManager.class);
  if(enabled(manager,OFFERS)){
   syncOfferTone(c,7000,false);
   manager.notify("alert-test",55,base(c,OFFERS,"test","account")
    .setContentTitle("RouteForge delivery alert test")
    .setContentText("The repeating alert tone and popup will stop automatically.")
    .setTimeoutAfter(7000).build());
  }
 }
 static void clear(Context c){
  stopOfferTone(c);
  try{
   NotificationManager manager=c.getSystemService(NotificationManager.class);
   JSONArray offers=ids(c);
   for(int i=0;i<offers.length();i++){String id=offers.getString(i);manager.cancel("offer:"+id,id.hashCode());}
   String a=Session.prefs(c).getString("active_assignment_alert","");
   if(!a.isEmpty())manager.cancel("assignment:"+a,a.hashCode());
  }catch(Exception ignored){}
 }
}
