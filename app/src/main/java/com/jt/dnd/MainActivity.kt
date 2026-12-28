package com.jt.dnd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jt.dnd.ui.AppGraph
import com.jt.dnd.ui.DharmaDiceNavHost
import com.jt.dnd.ui.theme.Test1Theme

/**
 * App entry activity. Populates [AppGraph] from the [DharmaDiceApp]
 * singleton (database + lazy Sarvam collaborators) and draws the D6 nav
 * host: library → progress → session setup → the three-zone Play Table.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Dependency locator init — ViewModels pull everything from here.
        AppGraph.database = (application as DharmaDiceApp).database
        AppGraph.promptSource = (application as DharmaDiceApp).promptSource
        AppGraph.imageCache = (application as DharmaDiceApp).imageCache
        AppGraph.responseImageCache = (application as DharmaDiceApp).responseImageCache
        AppGraph.appContext = application

        setContent {
            Test1Theme {
                DharmaDiceNavHost()
            }
        }
    }
}