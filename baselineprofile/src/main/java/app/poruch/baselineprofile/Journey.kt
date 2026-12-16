package app.poruch.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

const val PACKAGE = "app.poriad.android.dev"
private const val WAIT = 10_000L

/** Свіжа установка починає з онбордингу: пропускаємо його, геолокацію не даємо. */
fun MacrobenchmarkScope.passOnboarding() {
    if (!device.wait(Until.hasObject(By.text("Пропустити")), 3_000)) return
    device.findObject(By.text("Пропустити"))?.click()
    device.wait(Until.findObject(By.res("com.android.permissioncontroller", "permission_deny_button")), WAIT)?.click()
    device.wait(Until.findObject(By.text("Пропустити")), WAIT)?.click()
    device.wait(Until.hasObject(By.desc("Мапа")), WAIT)
    dismissTips()
}

/** Підказки першого знайомства й аркуш нагадувань. */
private fun MacrobenchmarkScope.dismissTips() {
    repeat(2) {
        device.wait(Until.findObject(By.text("Зрозуміло")), 1_500)?.click()
        device.findObject(By.text("Не зараз"))?.click()
    }
}

/** «Головна → Мапа → Деталі»: стрічка головної, мапа з колодою карток, деталі першої картки. */
fun MacrobenchmarkScope.journey() {
    device.wait(Until.hasObject(By.desc("Мапа")), WAIT)
    dismissTips()
    device.findObject(By.scrollable(true))?.let { feed ->
        feed.setGestureMargin(device.displayWidth / 5)
        feed.fling(Direction.DOWN); device.waitForIdle(); feed.fling(Direction.UP)
    }
    device.findObject(By.desc("Мапа")).click()
    device.wait(Until.hasObject(By.descStartsWith("Знайдено подій")), WAIT)
    dismissTips()
    val card = device.wait(Until.findObject(By.descContains("учасник").clickable(true)), WAIT)
        ?: device.wait(Until.findObject(By.descContains(" · ").clickable(true)), WAIT)
    card?.click()
    device.waitForIdle()
    device.findObject(By.scrollable(true))?.let { detail ->
        detail.setGestureMargin(device.displayWidth / 5)
        detail.fling(Direction.DOWN); device.waitForIdle()
    }
    device.pressBack(); device.waitForIdle()
}
