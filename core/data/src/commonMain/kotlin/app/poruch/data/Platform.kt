package app.poruch.data
import app.cash.sqldelight.db.SqlDriver
import io.ktor.client.HttpClient
expect fun platformHttpClient(): HttpClient
expect fun platformDatabaseDriver(): SqlDriver
/** Лише криптографічно стійкий генератор: з цього PKCE verifier і nonce входу. */
internal expect fun secureRandomBytes(count: Int): ByteArray
