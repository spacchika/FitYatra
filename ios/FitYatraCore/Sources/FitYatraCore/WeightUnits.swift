import Foundation

/// Conversion between the two weight units the app supports ("kg" and "lb").
/// Mirrors Android's domain/WeightUnits.kt.
public enum WeightUnits {
    public static let kg = "kg"
    public static let lb = "lb"
    public static let all = [kg, lb]

    /// Exact definition of the international pound.
    public static let kgPerLb = 0.45359237

    /// Multiplier that turns a weight in `from` into a weight in `to`.
    public static func factor(from: String, to: String) -> Double {
        if from == to { return 1 }
        return to == lb ? 1 / kgPerLb : kgPerLb
    }

    /// Converts a logged weight at full precision, so switching back and forth gives back the
    /// original numbers. Display code rounds to one decimal.
    public static func convert(_ weight: Double, from: String, to: String) -> Double {
        weight <= 0 ? weight : weight * factor(from: from, to: to)
    }

    /// Converts a plan target and rounds it to a loadable plate step in the new unit.
    public static func convertTarget(_ weight: Double, from: String, to: String) -> Double {
        weight <= 0 ? weight : Progression.roundToPlate(weight * factor(from: from, to: to), unit: to)
    }
}

extension AppData {
    /// Switches between kg and lb and converts every stored weight (logged sets, plan targets,
    /// body weight log, profile body weight and saved readiness adjustments) so the numbers stay
    /// correct, not just the label. Returns false when the unit is already `to`.
    @discardableResult
    public mutating func changeWeightUnit(to: String) -> Bool {
        let from = settings.unitSystem
        guard from != to, WeightUnits.all.contains(to) else { return false }
        for i in sets.indices { sets[i].weight = WeightUnits.convert(sets[i].weight, from: from, to: to) }
        for i in planExercises.indices { planExercises[i].weight = WeightUnits.convertTarget(planExercises[i].weight, from: from, to: to) }
        for i in bodyMetrics.indices { bodyMetrics[i].bodyWeight = WeightUnits.convert(bodyMetrics[i].bodyWeight, from: from, to: to) }
        for i in dailyReadiness.indices {
            guard var adj = dailyReadiness[i].adjustment else { continue }
            for j in adj.exercises.indices {
                adj.exercises[j].weight = WeightUnits.convertTarget(adj.exercises[j].weight, from: from, to: to)
                adj.exercises[j].originalWeight = WeightUnits.convertTarget(adj.exercises[j].originalWeight, from: from, to: to)
            }
            dailyReadiness[i].adjustmentJson = adj.toJson()
        }
        settings.bodyWeight = WeightUnits.convert(settings.bodyWeight, from: from, to: to)
        settings.unitSystem = to
        return true
    }
}
