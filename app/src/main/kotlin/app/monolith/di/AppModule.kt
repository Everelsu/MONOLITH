package app.monolith.di

import android.content.Context
import app.monolith.core.crypto.Argon2Kdf
import app.monolith.core.crypto.CryptoService
import app.monolith.core.crypto.KeyDerivation
import app.monolith.core.crypto.NativeArgon2Kdf
import app.monolith.core.crypto.VaultSession
import app.monolith.data.account.AccountRegistry
import app.monolith.data.sync.ConflictResolver
import app.monolith.domain.usecase.BreachIndex
import app.monolith.domain.usecase.CalculateVaultHealth
import app.monolith.domain.usecase.EvaluatePasswordStrength
import app.monolith.domain.usecase.GeneratePassword
import app.monolith.domain.usecase.GenerateTotp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.security.SecureRandom
import javax.inject.Singleton

/**
 * Сборка зависимостей.
 *
 * Всё, что живёт дольше одного экрана, создаётся здесь и ровно один раз:
 * [VaultSession] обязан быть единственным (иначе часть приложения считала бы
 * хранилище открытым, а часть — закрытым), а [BreachIndex] держит в памяти
 * 800 КБ и второй копии не заслуживает.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSecureRandom(): SecureRandom = SecureRandom()

    @Provides
    @Singleton
    fun provideCryptoService(random: SecureRandom): CryptoService = CryptoService(random)

    @Provides
    @Singleton
    fun provideArgon2Kdf(): Argon2Kdf = NativeArgon2Kdf()

    @Provides
    @Singleton
    fun provideKeyDerivation(kdf: Argon2Kdf, crypto: CryptoService): KeyDerivation =
        KeyDerivation(kdf, crypto)

    @Provides
    @Singleton
    fun provideVaultSession(): VaultSession = VaultSession()

    @Provides
    @Singleton
    fun provideAccountRegistry(@ApplicationContext context: Context): AccountRegistry =
        AccountRegistry(context)

    @Provides
    @Singleton
    fun provideBreachIndex(@ApplicationContext context: Context): BreachIndex =
        runCatching { BreachIndex.load(context) }
            // Без индекса приложение остаётся рабочим, просто одна из проверок
            // здоровья ничего не находит. Падать из-за ассета незачем.
            .getOrDefault(BreachIndex.EMPTY)

    @Provides
    @Singleton
    fun provideEvaluatePasswordStrength(
        @ApplicationContext context: Context,
        breachIndex: BreachIndex,
    ): EvaluatePasswordStrength = EvaluatePasswordStrength(
        breachIndex = breachIndex,
        // Словарь парольных фраз: фразу из его слов перебирают по словам, а не по буквам.
        commonWords = runCatching { GeneratePassword.loadWordlist(context).toHashSet() }.getOrDefault(emptySet()),
    )

    @Provides
    @Singleton
    fun provideCalculateVaultHealth(breachIndex: BreachIndex): CalculateVaultHealth =
        CalculateVaultHealth(breachIndex)

    @Provides
    @Singleton
    fun provideGeneratePassword(
        @ApplicationContext context: Context,
        random: SecureRandom,
    ): GeneratePassword = GeneratePassword(
        wordlist = runCatching { GeneratePassword.loadWordlist(context) }.getOrDefault(emptyList()),
        random = random,
    )

    @Provides
    @Singleton
    fun provideGenerateTotp(): GenerateTotp = GenerateTotp()

    @Provides
    @Singleton
    fun provideConflictResolver(): ConflictResolver = ConflictResolver()
}
