package com.example.ui.screens.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.entities.UserEntity
import com.example.data.repository.ProcurementRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.UserRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = true,
    val isCenterLinked: Boolean = false,
    val hasCachedUsers: Boolean = false,
    val currentUser: UserEntity? = null,
    val errorMessage: String? = null,
    val isBusy: Boolean = false,
    val lockoutSecondsRemaining: Int = 0
)

class AuthViewModel(private val repository: ProcurementRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _language = MutableStateFlow(repository.prefs.appLanguage)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    val allUsers: StateFlow<List<UserEntity>> = repository.observeAllUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeUsers: StateFlow<List<UserEntity>> = repository.observeActiveUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val prefs get() = repository.prefs

    init {
        refreshState()
    }

    fun refreshState() {
        viewModelScope.launch {
            val hasUsers = repository.hasAnyUsers()
            val lockSec = repository.getLoginLockoutRemainingSeconds()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isCenterLinked = repository.prefs.isDriveConfigured,
                    hasCachedUsers = hasUsers,
                    lockoutSecondsRemaining = lockSec
                )
            }
            if (lockSec > 0) startLockoutTicker()
            // Re-check remote deactivation silently if a user is already logged in
            val loggedIn = _uiState.value.currentUser
            if (loggedIn != null && !repository.isCurrentUserStillActive(loggedIn.userUuid)) {
                _uiState.update {
                    it.copy(
                        currentUser = null,
                        errorMessage = "Your account was deactivated by Admin."
                    )
                }
            }
        }
    }

    private fun startLockoutTicker() {
        viewModelScope.launch {
            while (true) {
                val remain = repository.getLoginLockoutRemainingSeconds()
                _uiState.update { it.copy(lockoutSecondsRemaining = remain) }
                if (remain <= 0) break
                delay(1000L)
            }
        }
    }

    fun toggleLanguage() {
        val next = if (_language.value == AppLanguage.ENGLISH) AppLanguage.HINDI else AppLanguage.ENGLISH
        repository.prefs.appLanguage = next
        _language.value = next
    }

    fun setLanguage(lang: AppLanguage) {
        repository.prefs.appLanguage = lang
        _language.value = lang
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun saveCenterConnection(
        webhookUrl: String,
        secret: String,
        rootFolderId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val res = repository.saveCenterConnection(webhookUrl, secret, rootFolderId)
        if (res.isSuccess) {
            _uiState.update {
                it.copy(
                    isCenterLinked = repository.prefs.isDriveConfigured,
                    errorMessage = null
                )
            }
        }
        onResult(res)
    }

    fun testCenterConnection(
        webhookUrl: String,
        secret: String,
        rootFolderId: String,
        onResult: (Result<String>) -> Unit
    ) {
        viewModelScope.launch {
            onResult(repository.testCenterConnection(webhookUrl, secret, rootFolderId))
        }
    }

    fun login(mobileOrUsername: String, password: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repository.authenticateUser(mobileOrUsername, password)
            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            hasCachedUsers = true,
                            currentUser = user,
                            errorMessage = null,
                            lockoutSecondsRemaining = 0
                        )
                    }
                    if (repository.prefs.isDriveConfigured) {
                        viewModelScope.launch {
                            repository.syncMastersFromSheet(user.displayName)
                        }
                    }
                },
                onFailure = { err ->
                    val lockSec = repository.getLoginLockoutRemainingSeconds()
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.message ?: "Login failed.",
                            lockoutSecondsRemaining = lockSec
                        )
                    }
                    if (lockSec > 0) startLockoutTicker()
                }
            )
        }
    }

    fun logout() {
        _uiState.update { it.copy(currentUser = null, errorMessage = null) }
        refreshState()
    }

    fun adminAddUser(
        mobileNumber: String,
        displayName: String,
        role: UserRole,
        password: String,
        syncToSheet: Boolean,
        onResult: (Result<UserEntity>) -> Unit
    ) {
        val actor = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            onResult(repository.adminCreateUser(actor, mobileNumber, displayName, role, password, syncToSheet))
        }
    }

    fun adminResetPassword(
        targetUuid: String,
        newMobileNumber: String?,
        newPassword: String,
        syncToSheet: Boolean,
        onResult: (Result<Unit>) -> Unit
    ) {
        val actor = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            onResult(repository.adminResetUserPassword(actor, targetUuid, newMobileNumber, newPassword, syncToSheet))
        }
    }

    fun adminToggleUser(targetUuid: String, onResult: (Result<Unit>) -> Unit) {
        val actor = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            onResult(repository.adminToggleUserActive(actor, targetUuid))
        }
    }

    fun refreshSheetUsers(onResult: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val res = repository.refreshSheetUsersStatus()
            val loggedIn = _uiState.value.currentUser
            if (loggedIn != null && !repository.isCurrentUserStillActive(loggedIn.userUuid)) {
                _uiState.update {
                    it.copy(
                        currentUser = null,
                        errorMessage = "Your account was deactivated by Admin."
                    )
                }
            }
            onResult(res)
        }
    }

    class Factory(private val repository: ProcurementRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthViewModel(repository) as T
    }
}
