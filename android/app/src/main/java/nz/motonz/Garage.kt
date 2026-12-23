package nz.motonz

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.*

class Garage(private val screen: Activity) {
    private val prefs = screen.getSharedPreferences("motorcycles",Context.MODE_PRIVATE)
    private fun bikes() = prefs.all.filterKeys { it.startsWith("bike.") }.values
        .mapNotNull { runCatching { Bike.decode(it as String) }.getOrNull() }
        .sortedBy { it.name.lowercase() }
    fun selected() = bikes().firstOrNull { it.id == prefs.getString("selected",null) }

    fun choose(current: Options, changed: (Bike?) -> Unit) {
        val all = bikes()
        val items = all.map { "${it.name}   ·   ${it.grade} RON" } +
            listOf("Add a motorcycle","Ride without a profile")
        AlertDialog.Builder(screen).setTitle("Motorcycles").setItems(items.toTypedArray()) { _, i ->
            when (i) {
                all.size -> edit(null,current,changed)
                all.size + 1 -> {
                    prefs.edit().remove("selected").apply()
                    changed(null)
                }
                else -> {
                    val bike = all[i]
                    AlertDialog.Builder(screen).setTitle(bike.name)
                        .setMessage("${bike.rangeKm} km full range · ${bike.reserveKm} km reserve · ${bike.grade} RON")
                        .setPositiveButton("Use bike") { _,_ ->
                            prefs.edit().putString("selected",bike.id).apply()
                            changed(bike)
                        }.setNeutralButton("Edit") { _,_ -> edit(bike,bike.roads,changed) }
                        .setNegativeButton("Delete") { _,_ ->
                            AlertDialog.Builder(screen).setMessage("Delete ${bike.name}?")
                                .setNegativeButton("Cancel",null).setPositiveButton("Delete") { _,_ ->
                                    val active = selected()?.id == bike.id
                                    prefs.edit().remove("bike."+bike.id).apply {
                                        if (active) remove("selected")
                                    }.apply()
                                    if (active) changed(null)
                                }.show()
                        }.show()
                }
            }
        }.show()
    }

    private fun edit(old: Bike?, roads: Options, changed: (Bike?) -> Unit) {
        val pad = (20*screen.resources.displayMetrics.density).toInt()
        val panel = LinearLayout(screen).apply { orientation=LinearLayout.VERTICAL; setPadding(pad,pad,pad,pad) }
        fun field(title: String, value: String, number: Boolean = true): EditText {
            panel.addView(TextView(screen).apply { text=title })
            return EditText(screen).apply {
                setSingleLine()
                if (number) inputType = InputType.TYPE_CLASS_NUMBER
                setText(value)
                panel.addView(this)
            }
        }
        fun toggle(title: String, initial: Boolean) = CheckBox(screen).apply {
            text=title
            isChecked=initial
            panel.addView(this)
        }
        val name = field("Motorcycle name",old?.name.orEmpty(),false)
        val range = field("Usual full-tank range (km)",old?.rangeKm?.toString().orEmpty())
        val reserve = field("Reserve to keep (km)",old?.reserveKm?.toString().orEmpty())
        val grade = field("Preferred petrol (91, 95, 98 or 100 RON)",old?.grade?.toString().orEmpty())
        val bends = toggle("Prefer winding roads",roads.bends)
        val highways = toggle("Avoid highways where possible",roads.avoidHighways)
        val sealed = toggle("Prefer sealed roads",roads.sealed)
        val dialog = AlertDialog.Builder(screen).setTitle("Motorcycle profile")
            .setView(ScrollView(screen).apply { addView(panel) }).setNegativeButton("Cancel",null)
            .setPositiveButton("Save & use",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val title = name.text.toString().trim()
            val km = range.text.toString().toIntOrNull() ?: 0
            val buffer = reserve.text.toString().toIntOrNull() ?: -1
            val octane = grade.text.toString().toIntOrNull() ?: 0
            when {
                title.length !in 1..60 -> name.error = "Enter 1 to 60 characters"
                km !in 1..5000 -> range.error = "Enter 1 to 5000 km"
                buffer !in 0 until km -> reserve.error = "Enter 0 to ${km-1} km"
                octane !in Bike.grades -> grade.error = "Choose 91, 95, 98 or 100"
                else -> {
                    val bike = Bike(title,km,buffer,octane,Options(bends.isChecked,highways.isChecked,sealed.isChecked),
                        old?.id ?: java.util.UUID.randomUUID().toString())
                    prefs.edit().putString("bike."+bike.id,bike.encode()).putString("selected",bike.id).apply()
                    dialog.dismiss()
                    changed(bike)
                }
            }
        }
    }
}
