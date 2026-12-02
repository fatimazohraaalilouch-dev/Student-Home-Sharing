package ma.shs.app.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ma.shs.app.data.ApiTenantProfileRepository
import ma.shs.app.data.ApiUserRepository
import ma.shs.app.data.TenantApi
import ma.shs.app.data.TenantProfileRepository
import ma.shs.app.data.UserApi
import ma.shs.app.data.UserRepository
import retrofit2.Retrofit
import javax.inject.Singleton

/** Lot B : API du profil de recherche, des établissements et des préférences du compte (S1-13). */
@Module
@InstallIn(SingletonComponent::class)
object TenantModule {

    @Provides @Singleton
    fun tenantApi(retrofit: Retrofit): TenantApi = retrofit.create(TenantApi::class.java)

    @Provides @Singleton
    fun userApi(retrofit: Retrofit): UserApi = retrofit.create(UserApi::class.java)

    @Provides @Singleton
    fun tenantProfileRepository(api: TenantApi): TenantProfileRepository = ApiTenantProfileRepository(api)

    @Provides @Singleton
    fun userRepository(api: UserApi): UserRepository = ApiUserRepository(api)
}
