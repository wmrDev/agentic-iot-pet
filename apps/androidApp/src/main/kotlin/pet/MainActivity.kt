package pet

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import pet.auth.AndroidCredentialStore
import pet.ui.PetApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = AndroidCredentialStore(applicationContext)
        setContent { PetApp(store) }
    }
}
