package app.lifeos.integrations

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContract
import app.lifeos.data.OrderEntity
import app.lifeos.data.OrderStatus
import app.lifeos.domain.Money

/** Hand-offs to other apps on the phone. No accounts, keys or servers. */
object Apps {
    /** "050-123 4567" → "972501234567"; international numbers keep their country code. */
    fun waNumber(phone: String): String? {
        var d = phone.filter { it.isDigit() || it == '+' }
        if (d.startsWith("+")) d = d.drop(1)
        d = d.filter { it.isDigit() }
        if (d.startsWith("00")) d = d.drop(2)
        if (d.startsWith("0")) d = "972" + d.drop(1)
        return d.takeIf { it.length >= 9 }
    }

    /** Opens a WhatsApp chat with [phone], text ready to send (the user presses send). */
    fun whatsapp(context: Context, phone: String, text: String = ""): Boolean {
        val n = waNumber(phone) ?: return false
        val uri = Uri.parse("https://wa.me/$n" + if (text.isNotBlank()) "?text=" + Uri.encode(text) else "")
        return start(context, Intent(Intent.ACTION_VIEW, uri))
    }

    /** A short status message to the customer about an order. */
    fun orderMessage(customerName: String, o: OrderEntity): String {
        val hi = if (customerName.isNotBlank()) "שלום ${customerName.split(' ').first()}," else "שלום,"
        val what = "ההזמנה \"${o.title}\""
        val body = when (o.status) {
            OrderStatus.OPEN -> "$what התקבלה ונמצאת בטיפול."
            OrderStatus.IN_PROGRESS -> "$what בהכנה."
            OrderStatus.SHIPPED -> "$what נשלחה" + (if (o.trackingNumber.isNotBlank()) ". מספר מעקב: ${o.trackingNumber}" else "") + "."
            OrderStatus.DELIVERED -> "$what סופקה. תודה שבחרת בנו!"
            OrderStatus.CANCELLED -> "$what בוטלה."
        }
        val pay = if (!o.paid && o.status != OrderStatus.CANCELLED && o.amount > 0) " לתשלום: ${Money.format(o.amount)}." else ""
        return "$hi $body$pay"
    }

    /** Navigation to an address: the phone offers Waze, Google Maps or any other map app. */
    fun navigate(context: Context, address: String): Boolean {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address)))
        if (start(context, Intent.createChooser(geo, "ניווט עם").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=" + Uri.encode(address) + "&navigate=yes")))
    }

    private fun start(context: Context, i: Intent): Boolean = try {
        if (context !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i); true
    } catch (_: ActivityNotFoundException) { false }

    /** Picks one phone number from the contacts app. Needs no contacts permission: Android grants access to the picked entry. */
    class PickPhone : ActivityResultContract<Unit, Uri?>() {
        override fun createIntent(context: Context, input: Unit) =
            Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data.takeIf { resultCode == Activity.RESULT_OK }
    }

    /** Name and number of the entry [PickPhone] returned. */
    fun readPicked(context: Context, uri: Uri): Pair<String, String>? = runCatching {
        context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
            ?.use { if (it.moveToFirst()) (it.getString(0) ?: "") to (it.getString(1) ?: "") else null }
    }.getOrNull()
}
