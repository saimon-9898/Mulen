package app.yokai.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.yokai.tv.data.DeviceRole
import app.yokai.tv.player.TvVideoPlayerActivity
import app.yokai.tv.ui.PhoneAppScreen
import app.yokai.tv.ui.TvHomeScreen
import app.yokai.tv.ui.YokaiViewModel
import app.yokai.tv.ui.theme.YokaiTheme

class MainActivity : ComponentActivity() {

    private val viewModel: YokaiViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleDeepLink(intent)

        setContent {
            val role by viewModel.roleFlow.collectAsStateWithLifecycle()
            YokaiTheme {
                if (role == DeviceRole.TV) {
                    TvHomeScreen(
                        viewModel = viewModel,
                        onPlay = { id, title, url, mime, host ->
                            startActivity(TvVideoPlayerActivity.createIntent(this, id, title, url, mime, host))
                        },
                    )
                } else {
                    PhoneAppScreen(
                        viewModel = viewModel,
                        onPlay = { id, title, url, mime, host ->
                            startActivity(TvVideoPlayerActivity.createIntent(this, id, title, url, mime, host))
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.dataString ?: return
        if (data.startsWith("yokai://pair")) {
            viewModel.pairFromQr(data)
        }
    }
}
