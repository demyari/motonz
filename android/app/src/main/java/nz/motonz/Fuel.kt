package nz.motonz

import org.json.JSONObject
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor

data class Bike(
    val name: String, val rangeKm: Int, val reserveKm: Int, val grade: Int,
    val roads: Options, val id: String = UUID.randomUUID().toString()
) {
    init {
        require(name.isNotBlank() && name.length <= 60)
        require(rangeKm in 1..5000 && reserveKm in 0 until rangeKm)
        require(grade in grades)
        require(UUID.fromString(id).toString() == id)
    }
    fun encode() = JSONObject().put("id",id).put("name",name).put("range",rangeKm)
        .put("reserve",reserveKm).put("grade",grade).put("curves",roads.bends)
        .put("highways",roads.avoidHighways).put("sealed",roads.sealed).toString()
    companion object {
        val grades = listOf(91,95,98,100)
        fun decode(text: String): Bike {
            val data = JSONObject(text)
            return Bike(data.getString("name"),data.getInt("range"),data.getInt("reserve"),
                data.getInt("grade"),Options(data.getBoolean("curves"),data.getBoolean("highways"),
                    data.getBoolean("sealed")),data.getString("id"))
        }
    }

    // Use the rider's current range only for this calculation. No full-tank fallback.
    fun plan(metres: Double, remainingKm: Int): FuelPlan {
        require(metres.isFinite() && metres >= 0 && remainingKm in 0..rangeKm)
        val usable = (remainingKm - reserveKm).coerceAtLeast(0)
        val shortfall = (metres - usable*1000.0).coerceAtLeast(0.0)
        val stops = ceil(shortfall / ((rangeKm-reserveKm)*1000.0)).toInt()
        return FuelPlan(grade, usable, stops, floor(remainingKm-metres/1000.0).toInt(), reserveKm)
    }
}

data class FuelPlan(val grade: Int, val usableKm: Int, val minimumStops: Int,
                    val arrivalWithoutStopKm: Int, val reserveKm: Int) {
    fun describe(): String {
        val rule = "$grade RON · $reserveKm km reserve"
        return when {
            usableKm == 0 -> "$rule\nAt or below reserve. Refuel before departure."
            minimumStops == 0 -> "$rule\nEstimated arrival range $arrivalWithoutStopKm km."
            else -> "$rule\nRefuel before $usableKm km. At least $minimumStops " +
                (if (minimumStops == 1) "fill needed." else "fills needed.")
        }
    }
}
