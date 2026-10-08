package app.monolith

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import app.monolith.core.security.AutoLockController
import app.monolith.core.security.IncognitoKeyboard
import app.monolith.core.security.ScreenGuard
import app.monolith.data.settings.SettingsStore
import app.monolith.ui.components.PixelReveal
import app.monolith.ui.navigation.MonolithNavHost
import app.monolith.ui.theme.MonolithTheme
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Единственная активность приложения.
 *
 * Наследуется от [FragmentActivity], а не от `ComponentActivity`: системный
 * диалог биометрии требует фрагментного хоста.
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var settings: SettingsStore

    @Inject lateinit var autoLock: AutoLockController

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        autoLock.start()
        ScreenGuard.protect(this, settings)

        setContent {
            // Обычный remember, не rememberSaveable: в строке секрет 2FA, и ему
            // нечего делать в сохранённом состоянии, которое система пишет на диск.
            var scannedOtpAuth by remember { mutableStateOf<String?>(null) }
            val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
                scannedOtpAuth = result.contents
            }

            MonolithTheme {
                // Холодный старт: системный сплэш со знаком переходит в первый
                // кадр с тем же знаком, и экран рассыпается по клеткам.
                PixelReveal(key = Unit, mark = true, durationMillis = 520) {
                    IncognitoKeyboard {
                        MonolithNavHost(
                            onScanQr = {
                                scanLauncher.launch(
                                    ScanOptions().apply {
                                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        setPrompt("Наведите камеру на QR-код двухфакторной защиты")
                                        setBeepEnabled(false)
                                        setOrientationLocked(true)
                                    },
                                )
                            },
                            scannedOtpAuth = scannedOtpAuth,
                            onScanConsumed = { scannedOtpAuth = null },
                        )
                    }
                }
            }
        }
    }
}
