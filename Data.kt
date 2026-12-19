package com.example.myfinances

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity data class Account(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val type: String, val opening: Double)
@Entity data class Txn(@PrimaryKey(autoGenerate = true) val id: Long = 0, val type: String, val accountId: Long, val toAccountId: Long? = null,
                       val amount: Double, val category: String, val note: String, val date: Long)
@Entity data class Budget(@PrimaryKey(autoGenerate = true) val id: Long = 0, val category: String, val monthlyLimit: Double)
@Entity data class Loan(@PrimaryKey(autoGenerate = true) val id: Long = 0, val person: String, val amount: Double, val lent: Boolean, val due: Long, val note: String)
@Entity data class LoanPay(@PrimaryKey(autoGenerate = true) val id: Long = 0, val loanId: Long, val amount: Double, val date: Long)
@Entity data class Bill(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val kind: String, val amount: Double, val due: Long, val monthly: Boolean)

@Dao interface Fdao {
    @Query("SELECT * FROM Account") fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM Txn ORDER BY date DESC") fun txns(): Flow<List<Txn>>
    @Query("SELECT * FROM Budget") fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM Loan ORDER BY due") fun loans(): Flow<List<Loan>>
    @Query("SELECT * FROM LoanPay ORDER BY date DESC") fun pays(): Flow<List<LoanPay>>
    @Query("SELECT * FROM Bill ORDER BY due") fun bills(): Flow<List<Bill>>
    @Upsert suspend fun up(x: Account)
    @Upsert suspend fun up(x: Txn)
    @Upsert suspend fun up(x: Budget)
    @Upsert suspend fun up(x: Loan)
    @Upsert suspend fun up(x: LoanPay)
    @Upsert suspend fun up(x: Bill)
    @Delete suspend fun del(x: Account)
    @Delete suspend fun del(x: Txn)
    @Delete suspend fun del(x: Budget)
    @Delete suspend fun del(x: Loan)
    @Delete suspend fun del(x: Bill)
    @Query("DELETE FROM Txn WHERE accountId=:id OR toAccountId=:id") suspend fun delTx(id: Long)
    @Query("DELETE FROM LoanPay WHERE loanId=:id") suspend fun delPays(id: Long)
}

@Database(entities = [Account::class, Txn::class, Budget::class, Loan::class, LoanPay::class, Bill::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): Fdao
    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context) = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "finances.db")
                .fallbackToDestructiveMigration().build().also { inst = it }
        }
    }
}
