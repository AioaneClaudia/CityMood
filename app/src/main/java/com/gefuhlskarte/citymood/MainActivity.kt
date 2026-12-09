package com.gefuhlskarte.citymood

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

import com.gefuhlskarte.citymood.context.LocationProvider
import com.gefuhlskarte.citymood.emotion.EmotionReading
import com.gefuhlskarte.citymood.data.CityMoodDatabase
import com.gefuhlskarte.citymood.repository.AuthManager
import com.gefuhlskarte.citymood.repository.MoodRepository
import com.gefuhlskarte.citymood.repository.TravelJournalRepository

import com.gefuhlskarte.citymood.ui_screens.camera.CameraScreen
import com.gefuhlskarte.citymood.ui_screens.home.HomeScreen
import com.gefuhlskarte.citymood.ui_screens.journal.TravelJournalScreen
import com.gefuhlskarte.citymood.ui_screens.login.LoginScreen
import com.gefuhlskarte.citymood.ui_screens.map.MapScreen

import com.gefuhlskarte.citymood.viewmodel.MoodViewModel
import com.gefuhlskarte.citymood.viewmodel.MoodViewModelFactory
import com.gefuhlskarte.citymood.viewmodel.TravelJournalViewModel
import com.gefuhlskarte.citymood.viewmodel.TravelJournalViewModelFactory

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val database = CityMoodDatabase.getDatabase(applicationContext)

        val moodRepository = MoodRepository(database.moodDao())
        val locationProvider = LocationProvider(applicationContext)
        val moodFactory = MoodViewModelFactory(moodRepository, locationProvider)

        val journalRepository =
            TravelJournalRepository(database.travelJournalDao())
        val journalFactory =
            TravelJournalViewModelFactory(journalRepository)

        val authManager = AuthManager()

        setContent {
            MaterialTheme {

                var isLoggedIn by remember {
                    mutableStateOf(authManager.isUserLoggedIn())
                }

                var showCamera by remember {
                    mutableStateOf(false)
                }

                var selectedMoodFromCamera by remember {
                    mutableStateOf("Calm")
                }

                // Citirea camerei confirmată de utilizator, trimisă apoi ViewModel-ului
                var pendingCameraReading by remember {
                    mutableStateOf<EmotionReading?>(null)
                }

                var selectedScreen by remember {
                    mutableStateOf("home")
                }

                if (!isLoggedIn) {

                    LoginScreen(
                        authManager = authManager,
                        onLoginSuccess = {
                            isLoggedIn = true
                            selectedScreen = "home"
                        }
                    )

                } else if (showCamera) {

                    CameraScreen(
                        onMoodSelected = { reading ->
                            selectedMoodFromCamera = reading.appMood
                            pendingCameraReading = reading
                            showCamera = false
                        },
                        onBack = {
                            showCamera = false
                        }
                    )

                } else {

                    val moodViewModel: MoodViewModel =
                        viewModel(factory = moodFactory)

                    LaunchedEffect(pendingCameraReading) {
                        pendingCameraReading?.let {
                            moodViewModel.setCameraDetection(it)
                            pendingCameraReading = null
                        }
                    }

                    val journalViewModel: TravelJournalViewModel =
                        viewModel(factory = journalFactory)

                    when (selectedScreen) {

                        "journal" -> {
                            TravelJournalScreen(
                                viewModel = journalViewModel,
                                onBack = {
                                    selectedScreen = "home"
                                }
                            )
                        }

                        "map" -> {
                            // Stările tuturor utilizatorilor, ascultate doar cât timp harta e deschisă
                            DisposableEffect(moodViewModel) {
                                moodViewModel.startObservingCommunityMoods()
                                onDispose { moodViewModel.stopObservingCommunityMoods() }
                            }

                            val communityMoods by moodViewModel.communityMoods
                                .collectAsStateWithLifecycle()
                            val communityStatus by moodViewModel.communityStatus
                                .collectAsStateWithLifecycle()

                            MapScreen(
                                initialMoodFilter = selectedMoodFromCamera,
                                communityMoods = communityMoods,
                                communityStatus = communityStatus,
                                onBack = {
                                    selectedScreen = "home"
                                }
                            )
                        }

                        else -> {
                            HomeScreen(
                                viewModel = moodViewModel,
                                initialMood = selectedMoodFromCamera,
                                onLogout = {
                                    authManager.logout()
                                    isLoggedIn = false
                                    selectedScreen = "home"
                                },
                                onOpenFaceDetector = {
                                    showCamera = true
                                },
                                onOpenTravelJournal = {
                                    selectedScreen = "journal"
                                },
                                onOpenMap = {
                                    selectedScreen = "map"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}