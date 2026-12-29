package com.example.gymtrackermobile.data.repository

import android.util.Log
import com.example.gymtrackermobile.BuildConfig
import com.example.gymtrackermobile.demo.DemoData
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.cancellation.CancellationException

data class AppUser(val uid: String, val displayName: String?, val email: String?)

interface AuthRepository {
    val currentUserFlow: Flow<AppUser?>
    fun currentUser(): AppUser?
    suspend fun login(email: String, password: String): Result<Unit>
    suspend fun register(name: String, email: String, password: String): Result<Unit>
    suspend fun loginWithGoogle(idToken: String): Result<Unit>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    fun logout()
}

fun AuthRepository(): AuthRepository =
    if (BuildConfig.DEMO) DemoAuthRepository else FirebaseAuthRepository()

/** Na demonstração há uma sessão já aberta e qualquer email e palavra-passe servem para voltar. */
private object DemoAuthRepository : AuthRepository {
    override val currentUserFlow = MutableStateFlow<AppUser?>(DemoData.user)
    override fun currentUser(): AppUser? = currentUserFlow.value
    override suspend fun login(email: String, password: String) = open()
    override suspend fun register(name: String, email: String, password: String) = open()
    override suspend fun loginWithGoogle(idToken: String) = open()
    override suspend fun sendPasswordReset(email: String) = Result.success(Unit)
    override fun logout() {
        currentUserFlow.value = null
    }

    private fun open(): Result<Unit> {
        currentUserFlow.value = DemoData.user
        return Result.success(Unit)
    }
}

private class FirebaseAuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : AuthRepository {

    override val currentUserFlow: Flow<AppUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { authInstance ->
            trySend(authInstance.currentUser?.toAppUser())
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override fun currentUser(): AppUser? = auth.currentUser?.toAppUser()

    private fun FirebaseUser.toAppUser() = AppUser(uid, displayName, email)

    override suspend fun login(email: String, password: String): Result<Unit> =
        try {
            auth.signInWithEmailAndPassword(email, password).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    override suspend fun register(name: String, email: String, password: String): Result<Unit> =
        try {
            val result = auth.createUserWithEmailAndPassword(email, password).await()
            result.user?.let { saveDisplayName(it, name) }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    /** Nesta altura a conta já existe: se o nome falhar, o registo conta na mesma como feito. */
    private suspend fun saveDisplayName(user: FirebaseUser, name: String) {
        try {
            val profile = UserProfileChangeRequest.Builder()
                .setDisplayName(name)
                .build()
            user.updateProfile(profile).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AuthRepository", "Conta criada, mas o nome não foi guardado", e)
        }
    }

    override suspend fun loginWithGoogle(idToken: String): Result<Unit> =
        try {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            auth.signInWithCredential(credential).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    override suspend fun sendPasswordReset(email: String): Result<Unit> =
        try {
            auth.sendPasswordResetEmail(email).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    override fun logout() {
        auth.signOut()
    }
}
