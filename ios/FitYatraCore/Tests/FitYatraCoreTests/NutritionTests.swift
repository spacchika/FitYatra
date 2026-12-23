import XCTest
@testable import FitYatraCore

/** Same cases as Android's NutritionTest. */
final class NutritionTests: XCTestCase {
    func settings(unit: String = "kg", weight: Double = 0, goal: String = "MAINTAIN", days: Int = 3, kcal: Int = 0, water: Int = 0) -> UserSettings {
        var s = UserSettings()
        s.unitSystem = unit; s.bodyWeight = weight; s.goal = goal; s.trainingDaysPerWeek = days; s.calorieGoal = kcal; s.waterGoalMl = water
        return s
    }

    func testCaloriesFollowGoal() {
        let maintain = Nutrition.suggestedCalories(.maintain, weightKg: 80, trainingDays: 3)
        XCTAssertEqual(maintain, 2550)
        XCTAssertLessThan(Nutrition.suggestedCalories(.loseFat, weightKg: 80, trainingDays: 3), maintain)
        XCTAssertGreaterThan(Nutrition.suggestedCalories(.buildMuscle, weightKg: 80, trainingDays: 3), maintain)
        XCTAssertEqual(Nutrition.suggestedCalories(.maintain, weightKg: nil, trainingDays: 3), Nutrition.defaultCalories)
    }

    func testWater() {
        XCTAssertEqual(Nutrition.suggestedWaterMl(weightKg: 80, trainingDays: 3), 2750)
        XCTAssertEqual(Nutrition.suggestedWaterMl(weightKg: 80, trainingDays: 5), 3250)
        XCTAssertEqual(Nutrition.suggestedWaterMl(weightKg: nil, trainingDays: 5), Nutrition.defaultWaterMl)
        XCTAssertEqual(Nutrition.suggestedWaterMl(weightKg: 30, trainingDays: 3), 1500)
    }

    func testPoundsAndCustomGoals() {
        let lb = settings(unit: "lb", weight: 176.37), kg = settings(weight: 80)
        XCTAssertEqual(Nutrition.calorieGoal(kg), Nutrition.calorieGoal(lb))
        XCTAssertEqual(Nutrition.waterGoalMl(kg), Nutrition.waterGoalMl(lb))
        let custom = settings(weight: 80, kcal: 1900, water: 3000)
        XCTAssertEqual(Nutrition.calorieGoal(custom), 1900)
        XCTAssertEqual(Nutrition.waterGoalMl(custom), 3000)
    }

    func testProteinAndUnits() {
        XCTAssertEqual(Nutrition.suggestedProteinG(.buildMuscle, weightKg: 80), 128)
        XCTAssertEqual(Nutrition.suggestedProteinG(.loseFat, weightKg: 80), 160)
        XCTAssertNil(Nutrition.suggestedProteinG(.loseFat, weightKg: nil))
        XCTAssertEqual(Nutrition.formatWater(250, "kg"), "250 ml")
        XCTAssertEqual(Nutrition.formatWater(1500, "kg"), "1.5 L")
        XCTAssertEqual(Nutrition.formatWater(2000, "kg"), "2 L")
        XCTAssertEqual(Nutrition.formatWater(237, "lb"), "8 fl oz")
        XCTAssertEqual(Nutrition.toMl(8, "lb"), 237)
        XCTAssertEqual(Nutrition.quickAddsMl("lb"), [237, 473])
        XCTAssertEqual(Nutrition.quickAddsMl("kg"), [250, 500])
    }

    func testMeals() {
        XCTAssertEqual(Meal.forHour(7), .breakfast)
        XCTAssertEqual(Meal.forHour(13), .lunch)
        XCTAssertEqual(Meal.forHour(19), .dinner)
        XCTAssertEqual(Meal.forHour(16), .snack)
        XCTAssertEqual(Meal.from("nonsense"), .snack)
    }

    func testLoggingWeekAndBackup() throws {
        var d = AppData()
        let today = date(2026, 12, 15, 9, 0)
        d.addFood(day: today, name: " Oats ", calories: 350, proteinG: 12, meal: .breakfast, now: today)
        d.addFood(day: today, name: "oats", calories: 350, proteinG: nil, meal: .snack, now: today.addingTimeInterval(60))
        d.addFood(day: Schedule.addDays(today, -2), name: "Rice", calories: 500, proteinG: nil, meal: .dinner, now: today.addingTimeInterval(-86400 * 2))
        d.addWater(day: today, ml: 250, now: today)
        d.addWater(day: today, ml: 0, now: today)
        XCTAssertEqual(d.food(on: today).map(\.name), ["Oats", "oats"])
        XCTAssertEqual(d.recentFoods.count, 2, "same name and calories count once")
        let week = d.weeklyCalories(end: today).map(\.1)
        XCTAssertEqual(week, [0, 0, 0, 0, 500, 0, 700])
        XCTAssertEqual(d.water(on: today).map(\.ml), [250])

        // Android backup shape
        let json = try JSONSerialization.jsonObject(with: d.encoded()) as! [String: Any]
        XCTAssertEqual(json["version"] as? Int, AppData.backupVersion)
        let food = (json["foodEntries"] as! [[String: Any]])[0]
        XCTAssertEqual(Set(food.keys), ["id", "epochDay", "loggedAt", "name", "calories", "proteinG", "meal"])
        let back = try AppData.decode(d.encoded())
        XCTAssertEqual(back.foodEntries, d.foodEntries)
        XCTAssertEqual(back.waterEntries, d.waterEntries)
    }
}
