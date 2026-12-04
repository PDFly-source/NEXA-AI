import fs from "node:fs";
import path from "node:path";
const root=process.cwd(), manifest=path.join(root,"android/app/src/main/AndroidManifest.xml");
if(!fs.existsSync(manifest))throw new Error("Android manifest missing after Capacitor project generation.");
let xml=fs.readFileSync(manifest,"utf8");
const permissions=["android.permission.SYSTEM_ALERT_WINDOW","android.permission.RECORD_AUDIO","android.permission.POST_NOTIFICATIONS","android.permission.CAMERA","android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS","android.permission.SCHEDULE_EXACT_ALARM"];
const manifestTag=xml.match(/<manifest\b[^>]*>/);
if(!manifestTag)throw new Error("Android manifest opening tag missing.");
const declarations=permissions.filter(p=>!xml.includes('android:name="'+p+'"')).map(p=>'    <uses-permission android:name="'+p+'"/>').join("\n");
if(declarations)xml=xml.replace(manifestTag[0],manifestTag[0]+"\n"+declarations);
fs.writeFileSync(manifest,xml);
const javaDir=path.join(root,"android/app/src/main/java/ai/nexa/personal");
fs.mkdirSync(javaDir,{recursive:true});
const plugin=`package ai.nexa.personal;
import android.Manifest;import android.app.Activity;import android.app.AlarmManager;import android.app.NotificationManager;import android.content.Context;import android.content.Intent;import android.net.Uri;import android.os.Build;import android.os.PowerManager;import android.provider.Settings;
import com.getcapacitor.*;import com.getcapacitor.annotation.*;
@CapacitorPlugin(name="NexaPermissions",permissions={@Permission(alias="microphone",strings={Manifest.permission.RECORD_AUDIO}),@Permission(alias="camera",strings={Manifest.permission.CAMERA}),@Permission(alias="notifications",strings={"android.permission.POST_NOTIFICATIONS"})})
public class NexaPermissionsPlugin extends Plugin{
 @PluginMethod public void checkStatus(PluginCall call){JSObject o=new JSObject();o.put("overlay",Settings.canDrawOverlays(getContext()));o.put("microphone",getPermissionState("microphone")==PermissionState.GRANTED);o.put("camera",getPermissionState("camera")==PermissionState.GRANTED);o.put("notifications",Build.VERSION.SDK_INT<33||getPermissionState("notifications")==PermissionState.GRANTED);PowerManager pm=(PowerManager)getContext().getSystemService(Context.POWER_SERVICE);o.put("battery",pm!=null&&pm.isIgnoringBatteryOptimizations(getContext().getPackageName()));o.put("accessibility",isAccessibilityEnabled());o.put("notificationAccess",isNotificationListenerEnabled());o.put("alarms",Build.VERSION.SDK_INT<31||((AlarmManager)getContext().getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms());o.put("dnd",((NotificationManager)getContext().getSystemService(Context.NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted());o.put("phone",false);o.put("callLog",false);o.put("contacts",false);o.put("sms",false);call.resolve(o);}
 @PluginMethod public void openSetting(PluginCall call){String p=call.getString("permission","");Intent i=null;switch(p){case "overlay":i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getContext().getPackageName()));break;case "battery":i=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getContext().getPackageName()));break;case "accessibility":i=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);break;case "notificationAccess":i=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);break;case "dnd":i=new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);break;case "alarms":if(Build.VERSION.SDK_INT>=31)i=new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getContext().getPackageName()));break;case "microphone":requestPermissionForAlias("microphone",call,"runtimeResult");return;case "camera":requestPermissionForAlias("camera",call,"runtimeResult");return;case "notifications":if(Build.VERSION.SDK_INT>=33){requestPermissionForAlias("notifications",call,"runtimeResult");return;}break;default:call.reject("This permission is not requested by NEXA.");return;}if(i==null){call.resolve();return;}try{getContext().startActivity(i);call.resolve();}catch(Exception e){call.reject("Unable to open Android settings: "+e.getMessage());}}
 @PermissionCallback private void runtimeResult(PluginCall call){call.resolve();}
 private boolean isAccessibilityEnabled(){try{int enabled=Settings.Secure.getInt(getContext().getContentResolver(),Settings.Secure.ACCESSIBILITY_ENABLED);if(enabled!=1)return false;String services=Settings.Secure.getString(getContext().getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);return services!=null&&services.toLowerCase().contains(getContext().getPackageName().toLowerCase());}catch(Exception e){return false;}}
 private boolean isNotificationListenerEnabled(){String enabled=Settings.Secure.getString(getContext().getContentResolver(),"enabled_notification_listeners");return enabled!=null&&enabled.contains(getContext().getPackageName());}
}`;
fs.writeFileSync(path.join(javaDir,"NexaPermissionsPlugin.java"),plugin);
const main=path.join(javaDir,"MainActivity.java");
let mainText=fs.existsSync(main)?fs.readFileSync(main,"utf8"):"package ai.nexa.personal;\nimport com.getcapacitor.BridgeActivity;\npublic class MainActivity extends BridgeActivity {}\n";
if(!mainText.includes("NexaPermissionsPlugin"))mainText=mainText.replace("import com.getcapacitor.BridgeActivity;","import com.getcapacitor.BridgeActivity;\nimport ai.nexa.personal.NexaPermissionsPlugin;").replace("public class MainActivity extends BridgeActivity {}","public class MainActivity extends BridgeActivity { @Override public void onCreate(android.os.Bundle savedInstanceState) { registerPlugin(NexaPermissionsPlugin.class); super.onCreate(savedInstanceState); } }");
fs.writeFileSync(main,mainText);

// Additional user-requested Android integrations: contacts, call log, dialer/SMS composer,
// accessibility screen reader/actions and notification listener access.
const extraPermissions=["android.permission.READ_CONTACTS","android.permission.READ_CALL_LOG"];
const rootTag=xml.match(/<manifest\\b[^>]*>/);
const extraDecl=extraPermissions.filter(p=>!xml.includes('android:name="'+p+'"')).map(p=>'    <uses-permission android:name="'+p+'"/>').join("\\n");
if(extraDecl&&rootTag)xml=xml.replace(rootTag[0],rootTag[0]+"\\n"+extraDecl);
const appTag=xml.match(/<application\\b[^>]*>/);
if(!appTag)throw new Error("Android application tag missing.");
const serviceXml=`
        <service android:name=".NexaAccessibilityService" android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" android:exported="false" android:label="NEXA Screen Assistant">
            <intent-filter><action android:name="android.accessibilityservice.AccessibilityService"/></intent-filter>
            <meta-data android:name="android.accessibilityservice" android:resource="@xml/nexa_accessibility_config"/>
        </service>
        <service android:name=".NexaNotificationListener" android:label="NEXA Notification Access" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" android:exported="false">
            <intent-filter><action android:name="android.service.notification.NotificationListenerService"/></intent-filter>
        </service>`;
if(!xml.includes("NexaAccessibilityService"))xml=xml.replace("</application>",serviceXml+"\\n    </application>");
fs.writeFileSync(manifest,xml);
const resXml=path.join(root,"android/app/src/main/res/xml");fs.mkdirSync(resXml,{recursive:true});
fs.writeFileSync(path.join(resXml,"nexa_accessibility_config.xml"),`<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
 android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
 android:accessibilityFeedbackType="feedbackGeneric" android:notificationTimeout="100"
 android:canRetrieveWindowContent="true" android:canPerformGestures="false"
 android:description="@string/nexa_accessibility_description" />`);
const values=path.join(root,"android/app/src/main/res/values");fs.mkdirSync(values,{recursive:true});
const strings=path.join(values,"strings.xml");let st=fs.existsSync(strings)?fs.readFileSync(strings,"utf8"):"<resources></resources>";
if(!st.includes("nexa_accessibility_description"))st=st.replace("</resources>",'<string name="nexa_accessibility_description">Lets NEXA read visible screen text when the user explicitly asks.</string></resources>');
fs.writeFileSync(strings,st);
const pluginPath=path.join(javaDir,"NexaPermissionsPlugin.java");
const plugin2=`package ai.nexa.personal;
import android.Manifest;import android.app.*;import android.content.*;import android.database.Cursor;import android.net.Uri;import android.os.*;import android.provider.*;import com.getcapacitor.*;import com.getcapacitor.annotation.*;import org.json.*;
@CapacitorPlugin(name="NexaPermissions",permissions={@Permission(alias="microphone",strings={Manifest.permission.RECORD_AUDIO}),@Permission(alias="camera",strings={Manifest.permission.CAMERA}),@Permission(alias="notifications",strings={"android.permission.POST_NOTIFICATIONS"}),@Permission(alias="contacts",strings={Manifest.permission.READ_CONTACTS}),@Permission(alias="callLog",strings={Manifest.permission.READ_CALL_LOG})})
public class NexaPermissionsPlugin extends Plugin{
 @PluginMethod public void checkStatus(PluginCall c){JSObject o=new JSObject();o.put("overlay",Settings.canDrawOverlays(getContext()));o.put("microphone",getPermissionState("microphone")==PermissionState.GRANTED);o.put("camera",getPermissionState("camera")==PermissionState.GRANTED);o.put("notifications",Build.VERSION.SDK_INT<33||getPermissionState("notifications")==PermissionState.GRANTED);PowerManager pm=(PowerManager)getContext().getSystemService(Context.POWER_SERVICE);o.put("battery",pm!=null&&pm.isIgnoringBatteryOptimizations(getContext().getPackageName()));o.put("accessibility",NexaAccessibilityService.instance!=null);o.put("notificationAccess",isNotificationListenerEnabled());o.put("alarms",Build.VERSION.SDK_INT<31||((AlarmManager)getContext().getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms());o.put("dnd",((NotificationManager)getContext().getSystemService(Context.NOTIFICATION_SERVICE)).isNotificationPolicyAccessGranted());o.put("contacts",getPermissionState("contacts")==PermissionState.GRANTED);o.put("callLog",getPermissionState("callLog")==PermissionState.GRANTED);o.put("phone",true);o.put("sms",true);c.resolve(o);}
 @PluginMethod public void openSetting(PluginCall c){String p=c.getString("permission","");Intent i=null;switch(p){case "overlay":i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getContext().getPackageName()));break;case "battery":i=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getContext().getPackageName()));break;case "accessibility":i=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);break;case "notificationAccess":i=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);break;case "dnd":i=new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);break;case "alarms":if(Build.VERSION.SDK_INT>=31)i=new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getContext().getPackageName()));break;case "microphone":requestPermissionForAlias("microphone",c,"runtimeResult");return;case "camera":requestPermissionForAlias("camera",c,"runtimeResult");return;case "notifications":if(Build.VERSION.SDK_INT>=33){requestPermissionForAlias("notifications",c,"runtimeResult");return;}break;case "contacts":requestPermissionForAlias("contacts",c,"runtimeResult");return;case "callLog":requestPermissionForAlias("callLog",c,"runtimeResult");return;default:c.reject("Unknown permission");return;}if(i==null){c.resolve();return;}try{getContext().startActivity(i);c.resolve();}catch(Exception e){c.reject(e.getMessage());}}
 @PluginMethod public void openDialer(PluginCall c){String n=c.getString("number","");Intent i=new Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(n)));i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);getContext().startActivity(i);c.resolve();}
 @PluginMethod public void composeSms(PluginCall c){String n=c.getString("number",""),body=c.getString("body","");Intent i=new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+Uri.encode(n)));i.putExtra("sms_body",body);i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);getContext().startActivity(i);c.resolve();}
 @PluginMethod public void listContacts(PluginCall c){if(getPermissionState("contacts")!=PermissionState.GRANTED){requestPermissionForAlias("contacts",c,"contactsResult");return;}JSONArray a=new JSONArray();Cursor cur=getContext().getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER},null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" ASC");if(cur!=null){while(cur.moveToNext()&&a.length()<200){JSONObject x=new JSONObject();try{x.put("name",cur.getString(0));x.put("number",cur.getString(1));a.put(x);}catch(Exception ignored){}}cur.close();}JSObject o=new JSObject();o.put("contacts",a);c.resolve(o);}
 @PluginMethod public void recentCalls(PluginCall c){if(getPermissionState("callLog")!=PermissionState.GRANTED){requestPermissionForAlias("callLog",c,"callLogResult");return;}JSONArray a=new JSONArray();Cursor cur=getContext().getContentResolver().query(CallLog.Calls.CONTENT_URI,new String[]{CallLog.Calls.CACHED_NAME,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE},null,null,CallLog.Calls.DATE+" DESC");if(cur!=null){while(cur.moveToNext()&&a.length()<50){JSONObject x=new JSONObject();try{x.put("name",cur.getString(0));x.put("number",cur.getString(1));x.put("type",cur.getInt(2));x.put("date",cur.getLong(3));a.put(x);}catch(Exception ignored){}}cur.close();}JSObject o=new JSObject();o.put("calls",a);c.resolve(o);}
 @PluginMethod public void readVisibleScreen(PluginCall c){if(NexaAccessibilityService.instance==null){c.reject("Enable NEXA Screen Assistant in Android Accessibility settings first.");return;}JSObject o=new JSObject();o.put("text",NexaAccessibilityService.instance.visibleText());c.resolve(o);}
 @PluginMethod public void tapVisibleText(PluginCall c){if(NexaAccessibilityService.instance==null){c.reject("Enable NEXA Screen Assistant in Android Accessibility settings first.");return;}boolean ok=NexaAccessibilityService.instance.tapText(c.getString("text",""));JSObject o=new JSObject();o.put("success",ok);c.resolve(o);}
 @PluginMethod public void recentNotifications(PluginCall c){JSONArray a=new JSONArray();for(JSONObject x:NexaNotificationListener.snapshot())a.put(x);JSObject o=new JSObject();o.put("notifications",a);c.resolve(o);}
 @PermissionCallback private void runtimeResult(PluginCall c){c.resolve();}@PermissionCallback private void contactsResult(PluginCall c){listContacts(c);}@PermissionCallback private void callLogResult(PluginCall c){recentCalls(c);}
 private boolean isNotificationListenerEnabled(){String s=Settings.Secure.getString(getContext().getContentResolver(),"enabled_notification_listeners");return s!=null&&s.contains(getContext().getPackageName());}
}`;
fs.writeFileSync(pluginPath,plugin2);

console.log("Installed NEXA permissions, accessibility, notification, contacts, call-log, dialer and SMS integrations.");
