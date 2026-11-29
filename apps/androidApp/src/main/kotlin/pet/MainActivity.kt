package pet

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import pet.auth.AndroidCredentialStore
import pet.auth.LocalLogin
import pet.ui.PetApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val login = LocalAccess.get(applicationContext)
        setContent { PetApp(login) }
    }
}

/** Process-wide login, so a recreated Activity (rotation) keeps the session and the failure counter. */
private object LocalAccess {
    @Volatile
    private var instance: LocalLogin? = null

    fun get(context: Context): LocalLogin = instance ?: synchronized(this) {
        instance ?: LocalLogin.withMonotonicClock(AndroidCredentialStore(context)).also { instance = it }
    }
}
