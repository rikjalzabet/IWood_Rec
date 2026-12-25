package hr.foi.smartwoodrecognition

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import hr.foi.smartwoodrecognition.ui.AplikacijaDrva_strgy_client
import hr.foi.smartwoodrecognition.ui.theme.SmartWoodRecognitionTheme

/** Jedina aktivnost aplikacije: ulazna točka koja postavi temu i prikaže [AplikacijaDrva_strgy_client]. */
class MainActivity : ComponentActivity() {
    /**
     * Postavi prikaz preko cijelog ekrana i sadržaj aplikacije.
     *
     * @param savedInstanceState spremljeno stanje aktivnosti (null pri prvom pokretanju)
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartWoodRecognitionTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AplikacijaDrva_strgy_client()
                }
            }
        }
    }
}
