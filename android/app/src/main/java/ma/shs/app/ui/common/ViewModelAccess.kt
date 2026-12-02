package ma.shs.app.ui.common

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import ma.shs.app.data.TenantProfileRepository
import ma.shs.app.data.UserRepository

/**
 * Les fragments du lot B ne sont pas @AndroidEntryPoint : les ViewModels reçoivent leurs dépendances
 * par ce point d'entrée Hilt et une Factory, sans ajouter de bibliothèque.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface RepositoriesEntryPoint {
    fun tenantProfileRepository(): TenantProfileRepository
    fun userRepository(): UserRepository
}

fun Context.repositories(): RepositoriesEntryPoint =
    EntryPointAccessors.fromApplication(applicationContext, RepositoriesEntryPoint::class.java)
