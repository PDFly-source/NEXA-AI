import fs from "node:fs";import path from "node:path";
const root=process.cwd(),manifest=path.join(root,"android/app/src/main/AndroidManifest.xml"),base=path.join(root,"android/app/src/main");
let xml=fs.readFileSync(manifest,"utf8");
const perms=["android.permission.READ_CONTACTS","android.permission.READ_CALL_LOG"];
const tag=xml.match(/<manifest\b[^>]*>/);if(!tag)throw Error("Manifest root missing");
const add=perms.filter(p=>!xml.includes('android:name="'+p+'"')).map(p=>'    <uses-permission android:name="'+p+'"/>').join("\n");
if(add)xml=xml.replace(tag[0],tag[0]+"\n"+add);
const app=xml.match(/<application\b[^>]*>/);if(!app)throw Error("Application tag missing");
const services=`
        <service android:name=".NexaAccessibilityService" android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" android:exported="true" android:label="NEXA Screen Assistant">
            <intent-filter><action android:name="android.accessibilityservice.AccessibilityService"/></intent-filter>
            <meta-data android:name="android.accessibilityservice" android:resource="@xml/nexa_accessibility_config"/>
        </service>
        <service android:name=".NexaNotificationListener" android:label="NEXA Notification Access" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" android:exported="false">
            <intent-filter><action android:name="android.service.notification.NotificationListenerService"/></intent-filter>
        </service>
        <service android:name=".NexaFloatingBubbleService" android:exported="false" />`;
if(!xml.includes("NexaAccessibilityService"))xml=xml.replace("</application>",services+"\n    </application>");
fs.writeFileSync(manifest,xml);
const java=path.join(base,"java/ai/nexa/personal");fs.mkdirSync(java,{recursive:true});
fs.writeFileSync(path.join(java,"NexaAccessibilityService.java"),`package ai.nexa.personal;
import android.accessibilityservice.AccessibilityService;import android.view.accessibility.AccessibilityEvent;import android.view.accessibility.AccessibilityNodeInfo;import java.util.ArrayList;import java.util.List;
public class NexaAccessibilityService extends AccessibilityService{
 public static volatile NexaAccessibilityService instance;
 @Override public void onServiceConnected(){instance=this;}
 @Override public void onAccessibilityEvent(AccessibilityEvent event){}
 @Override public void onInterrupt(){}
 @Override public void onDestroy(){if(instance==this)instance=null;super.onDestroy();}
 public String visibleText(){AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return "";StringBuilder out=new StringBuilder();collect(root,out,0);return out.toString();}
 private void collect(AccessibilityNodeInfo n,StringBuilder out,int depth){if(n==null||depth>35||out.length()>12000)return;CharSequence t=n.getText();if(t!=null&&t.length()>0)out.append(t).append('\\n');for(int i=0;i<n.getChildCount();i++)collect(n.getChild(i),out,depth+1);}
 public boolean tapText(String target){AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return false;return tap(root,target);}
 private boolean tap(AccessibilityNodeInfo n,String target){if(n==null)return false;CharSequence t=n.getText();CharSequence d=n.getContentDescription();boolean match=(t!=null&&t.toString().trim().equalsIgnoreCase(target.trim()))||(d!=null&&d.toString().trim().equalsIgnoreCase(target.trim()));if(match){AccessibilityNodeInfo current=n;for(int depth=0;current!=null&&depth<8;depth++){if(current.isClickable())return current.performAction(AccessibilityNodeInfo.ACTION_CLICK);current=current.getParent();}}for(int i=0;i<n.getChildCount();i++)if(tap(n.getChild(i),target))return true;return false;}
}`);
fs.writeFileSync(path.join(java,"NexaFloatingBubbleService.java"),"package ai.nexa.personal;\nimport android.app.Service;\nimport android.content.Intent;\nimport android.graphics.Color;\nimport android.graphics.PixelFormat;\nimport android.graphics.drawable.GradientDrawable;\nimport android.os.Build;\nimport android.os.IBinder;\nimport android.provider.Settings;\nimport android.view.Gravity;\nimport android.view.WindowManager;\nimport android.widget.TextView;\npublic class NexaFloatingBubbleService extends Service {\n private WindowManager manager; private TextView bubble;\n @Override public void onCreate(){super.onCreate();manager=(WindowManager)getSystemService(WINDOW_SERVICE);}\n @Override public int onStartCommand(Intent intent,int flags,int startId){\n  if(intent!=null&&\"hide\".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}\n  if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}\n  if(bubble!=null)return START_NOT_STICKY;\n  bubble=new TextView(this);bubble.setText(\"N\");bubble.setTextColor(Color.WHITE);bubble.setTextSize(23);bubble.setGravity(Gravity.CENTER);\n  GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{Color.rgb(34,211,238),Color.rgb(99,102,241),Color.rgb(124,58,237)});bg.setShape(GradientDrawable.OVAL);bg.setStroke(2,Color.WHITE);bubble.setBackground(bg);\n  int type=Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE;\n  WindowManager.LayoutParams p=new WindowManager.LayoutParams(dp(58),dp(58),type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);\n  p.gravity=Gravity.TOP|Gravity.END;p.x=dp(16);p.y=dp(220);\n  bubble.setOnClickListener(v->{Intent launch=getPackageManager().getLaunchIntentForPackage(getPackageName());if(launch!=null){launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);startActivity(launch);}stopSelf();});\n  try{manager.addView(bubble,p);}catch(Exception e){bubble=null;stopSelf();}\n  return START_NOT_STICKY;\n }\n private int dp(int value){return (int)(value*getResources().getDisplayMetrics().density+0.5f);}\n @Override public void onDestroy(){if(bubble!=null){try{manager.removeView(bubble);}catch(Exception ignored){}bubble=null;}super.onDestroy();}\n @Override public IBinder onBind(Intent intent){return null;}\n}");
fs.writeFileSync(path.join(java,"NexaNotificationListener.java"),`package ai.nexa.personal;
import android.service.notification.NotificationListenerService;import android.service.notification.StatusBarNotification;import java.util.ArrayDeque;import java.util.ArrayList;import java.util.List;import org.json.JSONObject;
public class NexaNotificationListener extends NotificationListenerService{
 public static final ArrayDeque<JSONObject> recent=new ArrayDeque<>();
 @Override public void onNotificationPosted(StatusBarNotification sbn){if(sbn==null||sbn.getNotification()==null)return;CharSequence title=sbn.getNotification().extras.getCharSequence("android.title"),text=sbn.getNotification().extras.getCharSequence("android.text");JSONObject row=new JSONObject();try{row.put("packageName",sbn.getPackageName());row.put("title",title==null?"":title.toString());row.put("text",text==null?"":text.toString());row.put("time",sbn.getPostTime());synchronized(recent){recent.addFirst(row);while(recent.size()>50)recent.removeLast();}}catch(Exception ignored){}}
 public static List<JSONObject> snapshot(){synchronized(recent){return new ArrayList<>(recent);}}
}`);
const res=path.join(base,"res/xml");fs.mkdirSync(res,{recursive:true});
fs.writeFileSync(path.join(res,"nexa_accessibility_config.xml"),`<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
 android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
 android:accessibilityFeedbackType="feedbackGeneric" android:notificationTimeout="100"
 android:canRetrieveWindowContent="true" android:canPerformGestures="false"
 android:description="@string/nexa_accessibility_description" />`);
const strings=path.join(base,"res/values/strings.xml");let st=fs.existsSync(strings)?fs.readFileSync(strings,"utf8"):'<resources></resources>';
if(!st.includes("nexa_accessibility_description"))st=st.replace("</resources>",'<string name="nexa_accessibility_description">Allows NEXA to read visible screen text and perform only user-requested actions.</string></resources>');
fs.writeFileSync(strings,st);
console.log("Installed accessibility and notification listener services.");
