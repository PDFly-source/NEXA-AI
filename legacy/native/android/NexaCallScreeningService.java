package ai.nexa.personal;

import android.net.Uri;
import android.telecom.Call;
import android.telecom.CallScreeningService;
import android.util.Log;

/**
 * Announces incoming calls out loud.
 *
 * It only reads the caller name/number while a call is ringing, never records audio and
 * never blocks a call: the response always allows it through. Answering or ending a call
 * is left to the phone's own dialer, which is what the setup sheet explains.
 */
public class NexaCallScreeningService extends CallScreeningService {

    private static final String TAG = "NexaCalls";

    @Override
    public void onScreenCall(Call.Details details) {
        try {
            if (details != null && details.getCallDirection() == Call.Details.DIRECTION_INCOMING) {
                String who = callerName(details);
                NexaBridge.remember(this, NexaBridge.KEY_LAST_CALL, who);
                NexaBridge.speak(this, "Incoming call from " + who);
                Log.i(TAG, "announced call from " + who);
            }
        } catch (Exception e) {
            Log.w(TAG, "announce failed", e);
        }
        try {
            CallResponse response = new CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(false)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build();
            respondToCall(details, response);
        } catch (Exception e) {
            Log.w(TAG, "respondToCall failed", e);
        }
    }

    private String callerName(Call.Details details) {
        try {
            CharSequence name = details.getContactDisplayName();
            if (name != null && name.toString().trim().length() > 0) return name.toString().trim();
            Uri handle = details.getHandle();
            if (handle != null) {
                String number = handle.getSchemeSpecificPart();
                if (number != null && number.length() > 0) return number;
            }
        } catch (Exception ignored) {}
        return "an unknown number";
    }
}
