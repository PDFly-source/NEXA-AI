import fs from "node:fs";
import path from "node:path";
const root=process.cwd(), manifest=path.join(root,"android/app/src/main/AndroidManifest.xml");
if(!fs.existsSync(manifest))throw new Error("Android manifest missing after Capacitor project generation.");
let xml=fs.readFileSync(manifest,"utf8");
const permissions=["android.permission.SYSTEM_ALERT_WINDOW","android.permission.RECORD_AUDIO","android.permission.POST_NOTIFICATIONS","android.permission.CAMERA","android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS","android.permission.SCHEDULE_EXACT_ALARM"];
const manifestTag=xml.match(/<manifest\\b[^>]*>/);
if(!manifestTag)throw new Error("Android manifest opening tag missing.");
const declarations=permissions.filter(p=>!xml.includes('android:name="'+p+'"')).map(p=>'    <uses-permission android:name="'+p+'"/>').join("\\n");
if(declarations)xml=xml.replace(manifestTag[0],manifestTag[0]+"\\n"+declarations);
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
console.log("Installed NEXA native permission bridge and Android manifest permissions.");
