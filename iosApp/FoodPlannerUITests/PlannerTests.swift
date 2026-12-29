import XCTest

/// Runs on the CI simulator. The tests run A→Z and share one installation.
final class PlannerTests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
        app.launch()
    }

    private func capture(_ name: String) {
        let shot = XCUIScreen.main.screenshot()
        if let dir = ProcessInfo.processInfo.environment["SCREENSHOT_DIR"] {
            try? shot.pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("\(name).png"))
            try? app.debugDescription.write(toFile: "\(dir)/\(name).txt", atomically: true, encoding: .utf8)
        }
    }

    /// Compose merges a row's texts into one label ("Curry, Makes 4 servings"; "Monday, Choose day").
    /// The exact label is preferred, then a row starting with the text, then one ending with it.
    private func item(_ text: String) -> XCUIElement {
        let all = app.descendants(matching: .any)
        for format in ["label == %@", "label BEGINSWITH %@", "label ENDSWITH %@"] {
            let argument = format.contains("==") ? text : format.contains("BEGINS") ? text + "," : ", " + text
            let match = all.matching(NSPredicate(format: format, argument)).firstMatch
            if match.exists { return match }
        }
        return all.matching(NSPredicate(format: "label == %@", text)).firstMatch
    }

    private func see(_ text: String, _ shot: String, timeout: TimeInterval = 20) {
        let found = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch.waitForExistence(timeout: timeout)
        capture(shot)
        XCTAssertTrue(found, "\(shot): \(text) did not appear")
    }

    private func tap(_ text: String) {
        for _ in 0..<20 where !item(text).exists { usleep(500_000) }
        let element = item(text)
        if !element.exists { capture("missing"); XCTFail("\(text) did not appear") }
        element.tap()
        usleep(500_000)
    }

    private func type(_ label: String, _ text: String) {
        let fits = NSPredicate(format: "label BEGINSWITH %@ OR placeholderValue BEGINSWITH %@ OR value BEGINSWITH %@", label, label, label)
        let target = app.descendants(matching: .any)
            .matching(NSPredicate(format: "elementType IN %@", [XCUIElement.ElementType.textView.rawValue, XCUIElement.ElementType.textField.rawValue]))
            .matching(fits).firstMatch
        if !target.waitForExistence(timeout: 10) { capture("missing"); XCTFail("field \(label) did not appear") }
        target.tap()
        app.typeText(text)
    }

    /// There is no back key and no return key on the number pad: a tap on the title closes the keyboard.
    private func closeKeyboard(_ title: String) {
        item(title).tap()
        usleep(700_000)
        XCTAssertFalse(app.keyboards.firstMatch.exists, "the keyboard stayed open")
    }

    /// Two weekly times on neighbouring days keep the shopping window at three meals.
    func testA_PlanAndShop() {
        see("This week", "01_week", timeout: 90)
        tap("Recipes")
        tap("New recipe")
        type("Name", "Curry")
        closeKeyboard("Makes servings")
        tap("More: Makes servings")
        tap("More: Makes servings")
        tap("Add ingredient")
        type("Name or barcode number", "Rice")
        closeKeyboard("Add ingredient")
        tap("Create \"Rice\"")
        see("New ingredient", "02_ingredient")
        tap("Save")
        type("Amount", "400")
        closeKeyboard("Usually for")
        capture("03_recipe")
        tap("Save")
        see("4 servings", "04_recipes")

        tap("More")
        tap("Shopping times")
        for day in weekdays() {
            tap("Add weekly time")
            tap("Choose day")
            tap(day)
            tap("Before")
            tap("Breakfast")
            tap("Add")
        }
        see("before breakfast", "05_times")
        tap("Back")

        tap("Next shopping")
        see("3 meals still open", "06_open")
        tap("Breakfast")
        tap("Curry")
        see("2 left over for a later meal", "07_meal")
        tap("Back")
        see("2 meals still open", "08_open")
        tap("Lunch")
        see("2 left over", "09_leftovers")
        tap("Curry")
        see("Leftovers: Curry", "10_leftovers")
        tap("Back")
        tap("Skip")
        tap("Compile shopping list")
        see("buy 400 g", "11_list")
        tap("In stock?")
        type("In stock", "150")
        tap("Save")
        see("buy 250 g of 400 g", "12_stock")
        type("Add something else", "Dish soap\n")
        see("Dish soap", "13_extra")
    }

    func testB_RelaunchKeepsTheList() {
        tap("Next shopping")
        see("buy 250 g of 400 g", "20_relaunched", timeout: 60)
    }

    /// Joins the family library on the Firebase emulator and uploads the plan.
    func testC_FamilySync() throws {
        guard let code = ProcessInfo.processInfo.environment["SHARE_CODE"], !code.isEmpty else { throw XCTSkip("no SHARE_CODE") }
        tap("More")
        tap("Family sync")
        type("Connection code", code)
        type("Your name", "Alex")
        closeKeyboard("Family sync")
        tap("Connect")
        see("Up to date", "30_connected", timeout: 40)
    }

    /// Tomorrow and the day after, as the app names them.
    private func weekdays() -> [String] {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US")
        f.dateFormat = "EEEE"
        return [1, 2].map { f.string(from: Calendar.current.date(byAdding: .day, value: $0, to: Date())!) }
    }
}
