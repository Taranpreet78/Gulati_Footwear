package com.gulatifootwear.billing

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "products", indices = [Index(value = ["barcode"], unique = true)])
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val barcode: String,
    val name: String,
    val size: String = "",
    val brand: String = "",
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double,
    val stock: Int = 0,
    val imagePath: String? = null
)

@Entity(tableName = "invoices")
data class Invoice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val invoiceNo: String,
    val customerName: String,
    val customerPhone: String,
    val subtotal: Double,
    val discount: Double,
    val gstPercent: Double,
    val total: Double,
    val paymentMode: String,
    val pdfPath: String
)

@Entity(tableName = "invoice_items", indices = [Index("invoiceId"), Index("createdAt")])
data class InvoiceItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceId: Long,
    val createdAt: Long,
    val productId: Long,
    val barcode: String,
    val productName: String,
    val size: String,
    val quantity: Int,
    val sellingPrice: Double,
    val purchasePrice: Double
)

@Entity(tableName = "expenses", indices = [Index("createdAt")])
data class ShopExpense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val title: String,
    val amount: Double,
    val note: String = ""
)

@Entity(tableName = "wholesalers")
data class Wholesaler(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val note: String = "")

@Entity(tableName = "wholesaler_purchases", indices = [Index("wholesalerId"), Index("purchaseDate")])
data class WholesalerPurchase(@PrimaryKey(autoGenerate = true) val id: Long = 0, val wholesalerId: Long, val purchaseDate: Long, val billAmount: Double, val billNumber: String = "", val note: String = "", val photoPathsJson: String = "[]")

@Entity(tableName = "wholesaler_payments", indices = [Index("wholesalerId"), Index("paymentDate")])
data class WholesalerPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val wholesalerId: Long, val paymentDate: Long, val amount: Double, val note: String = "")

@Entity(tableName = "hosiery_factories")
data class HosieryFactory(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val note: String = "")
@Entity(tableName = "hosiery_factory_bills", indices = [Index("factoryId"), Index("billDate")])
data class HosieryFactoryBill(@PrimaryKey(autoGenerate = true) val id: Long = 0, val factoryId: Long, val billDate: Long, val amount: Double, val billNumber: String = "", val note: String = "")
@Entity(tableName = "hosiery_factory_payments", indices = [Index("factoryId"), Index("paymentDate")])
data class HosieryFactoryPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val factoryId: Long, val paymentDate: Long, val amount: Double, val note: String = "")
@Entity(tableName = "hosiery_buyers")
data class HosieryBuyer(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val note: String = "")
@Entity(tableName = "hosiery_sales", indices = [Index("buyerId"), Index("billDate")])
data class HosierySale(@PrimaryKey(autoGenerate = true) val id: Long = 0, val buyerId: Long, val billDate: Long, val amount: Double, val billNumber: String = "", val note: String = "")
@Entity(tableName = "hosiery_collections", indices = [Index("buyerId"), Index("collectionDate")])
data class HosieryCollection(@PrimaryKey(autoGenerate = true) val id: Long = 0, val buyerId: Long, val collectionDate: Long, val amount: Double, @ColumnInfo(defaultValue = "0.0") val discount: Double = 0.0, val note: String = "")



@Entity(tableName = "oil_suppliers")
data class OilSupplier(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val note: String = "")
@Entity(tableName = "oil_purchases", indices = [Index("supplierId"), Index("purchaseDate")])
data class OilPurchase(@PrimaryKey(autoGenerate = true) val id: Long = 0, val supplierId: Long, val purchaseDate: Long, val amount: Double, val billNumber: String = "", val note: String = "", val purchaseType: String = "Bill")
@Entity(tableName = "oil_supplier_payments", indices = [Index("supplierId"), Index("paymentDate")])
data class OilSupplierPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val supplierId: Long, val paymentDate: Long, val amount: Double, val note: String = "", val paymentType: String = "Bill", @ColumnInfo(defaultValue = "0.0") val rebateAmount: Double = 0.0)
@Entity(tableName = "oil_customers")
data class OilCustomer(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val phone: String = "", val note: String = "")
@Entity(tableName = "oil_sales", indices = [Index("customerId"), Index("saleDate")])
data class OilSale(@PrimaryKey(autoGenerate = true) val id: Long = 0, val customerId: Long, val saleDate: Long, val amount: Double, val billNumber: String = "", val note: String = "", val saleType: String = "Bill")
@Entity(tableName = "oil_collections", indices = [Index("customerId"), Index("collectionDate")])
data class OilCollection(@PrimaryKey(autoGenerate = true) val id: Long = 0, val customerId: Long, val collectionDate: Long, val amount: Double, val note: String = "", val collectionType: String = "Cash")
@Entity(tableName = "oil_returns", indices = [Index("customerId"), Index("returnDate")])
data class OilReturn(@PrimaryKey(autoGenerate = true) val id: Long = 0, val customerId: Long, val returnDate: Long, val amount: Double, val billNumber: String = "", val note: String = "", val returnType: String = "Bill")

@Entity(tableName = "rental_rooms")
data class RentalRoom(@PrimaryKey(autoGenerate = true) val id: Long = 0, val roomName: String, val createdAt: Long = System.currentTimeMillis())
@Entity(tableName = "room_tenants", indices = [Index("roomId"), Index("startDate")])
data class RoomTenant(@PrimaryKey(autoGenerate = true) val id: Long = 0, val roomId: Long, val name: String, val phone: String = "", val address: String = "", val idProofPath: String? = null, val monthlyRent: Double, val persons: Int = 1, val startDate: Long, val endDate: Long? = null, val notes: String = "", val active: Boolean = true)
@Entity(tableName = "rent_payments", indices = [Index("tenantId"), Index("paymentDate")])
data class RentPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val tenantId: Long, val paymentDate: Long, val amount: Double, val note: String = "")
@Entity(tableName = "electricity_bills", indices = [Index("tenantId"), Index("billDate")])
data class RentalElectricityBill(@PrimaryKey(autoGenerate = true) val id: Long = 0, val tenantId: Long, val billDate: Long, val previousReading: Double = 0.0, val currentReading: Double = 0.0, val units: Double = 0.0, val amount: Double, @ColumnInfo(defaultValue = "0.0") val previousBalance: Double = 0.0, val manualAmount: Boolean = false, val note: String = "")
@Entity(tableName = "electricity_payments", indices = [Index("billId"), Index("paymentDate")])
data class RentalElectricityPayment(@PrimaryKey(autoGenerate = true) val id: Long = 0, val billId: Long, val paymentDate: Long, val amount: Double, val note: String = "")

@Dao
interface ShopDao {

    @Query("SELECT * FROM oil_suppliers ORDER BY name COLLATE NOCASE") suspend fun allOilSuppliers(): List<OilSupplier>
    @Insert suspend fun addOilSupplier(item: OilSupplier): Long
    @Update suspend fun updateOilSupplier(item: OilSupplier)
    @Query("DELETE FROM oil_suppliers WHERE id=:id") suspend fun deleteOilSupplier(id: Long)
    @Insert suspend fun addOilPurchase(item: OilPurchase): Long
    @Update suspend fun updateOilPurchase(item: OilPurchase)
    @Query("DELETE FROM oil_purchases WHERE id=:id") suspend fun deleteOilPurchase(id: Long)
    @Insert suspend fun addOilSupplierPayment(item: OilSupplierPayment): Long
    @Update suspend fun updateOilSupplierPayment(item: OilSupplierPayment)
    @Query("DELETE FROM oil_supplier_payments WHERE id=:id") suspend fun deleteOilSupplierPayment(id: Long)
    @Query("SELECT * FROM oil_purchases WHERE supplierId=:id ORDER BY purchaseDate DESC,id DESC") suspend fun oilPurchases(id: Long): List<OilPurchase>
    @Query("SELECT * FROM oil_supplier_payments WHERE supplierId=:id ORDER BY paymentDate DESC,id DESC") suspend fun oilSupplierPayments(id: Long): List<OilSupplierPayment>
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_purchases WHERE supplierId=:id") suspend fun oilSupplierPurchased(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_supplier_payments WHERE supplierId=:id") suspend fun oilSupplierPaid(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_purchases") suspend fun totalOilPurchases(): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_supplier_payments") suspend fun totalOilSupplierPayments(): Double
    @Query("SELECT * FROM oil_customers ORDER BY name COLLATE NOCASE") suspend fun allOilCustomers(): List<OilCustomer>
    @Insert suspend fun addOilCustomer(item: OilCustomer): Long
    @Update suspend fun updateOilCustomer(item: OilCustomer)
    @Query("DELETE FROM oil_customers WHERE id=:id") suspend fun deleteOilCustomer(id: Long)
    @Insert suspend fun addOilSale(item: OilSale): Long
    @Update suspend fun updateOilSale(item: OilSale)
    @Query("DELETE FROM oil_sales WHERE id=:id") suspend fun deleteOilSale(id: Long)
    @Insert suspend fun addOilCollection(item: OilCollection): Long
    @Update suspend fun updateOilCollection(item: OilCollection)
    @Query("DELETE FROM oil_collections WHERE id=:id") suspend fun deleteOilCollection(id: Long)
    @Insert suspend fun addOilReturn(item: OilReturn): Long
    @Update suspend fun updateOilReturn(item: OilReturn)
    @Query("DELETE FROM oil_returns WHERE id=:id") suspend fun deleteOilReturn(id: Long)
    @Query("SELECT * FROM oil_sales WHERE customerId=:id ORDER BY saleDate DESC,id DESC") suspend fun oilSales(id: Long): List<OilSale>
    @Query("SELECT * FROM oil_collections WHERE customerId=:id ORDER BY collectionDate DESC,id DESC") suspend fun oilCollections(id: Long): List<OilCollection>
    @Query("SELECT * FROM oil_returns WHERE customerId=:id ORDER BY returnDate DESC,id DESC") suspend fun oilReturns(id: Long): List<OilReturn>
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_sales WHERE customerId=:id") suspend fun oilCustomerSold(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_collections WHERE customerId=:id") suspend fun oilCustomerCollected(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_sales") suspend fun totalOilSales(): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM oil_collections") suspend fun totalOilCollections(): Double
    @Query("DELETE FROM oil_purchases") suspend fun deleteAllOilPurchases()
    @Query("DELETE FROM oil_supplier_payments") suspend fun deleteAllOilSupplierPayments()
    @Query("DELETE FROM oil_suppliers") suspend fun deleteAllOilSuppliers()
    @Query("DELETE FROM oil_sales") suspend fun deleteAllOilSales()
    @Query("DELETE FROM oil_collections") suspend fun deleteAllOilCollections()
    @Query("DELETE FROM oil_returns") suspend fun deleteAllOilReturns()
    @Query("DELETE FROM oil_customers") suspend fun deleteAllOilCustomers()
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilSuppliers(items: List<OilSupplier>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilPurchases(items: List<OilPurchase>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilSupplierPayments(items: List<OilSupplierPayment>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilCustomers(items: List<OilCustomer>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilSales(items: List<OilSale>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilCollections(items: List<OilCollection>)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun restoreOilReturns(items: List<OilReturn>)


    @Query("SELECT * FROM rental_rooms ORDER BY id") suspend fun allRentalRooms(): List<RentalRoom>
    @Insert suspend fun addRentalRoom(item: RentalRoom): Long
    @Update suspend fun updateRentalRoom(item: RentalRoom)
    @Query("DELETE FROM rental_rooms WHERE id = :id") suspend fun deleteRentalRoom(id: Long)
    @Query("SELECT * FROM room_tenants WHERE roomId = :roomId ORDER BY startDate DESC, id DESC") suspend fun tenantsForRoom(roomId: Long): List<RoomTenant>
    @Query("SELECT * FROM room_tenants WHERE active = 1 ORDER BY roomId") suspend fun activeRoomTenants(): List<RoomTenant>
    @Insert suspend fun addRoomTenant(item: RoomTenant): Long
    @Update suspend fun updateRoomTenant(item: RoomTenant)
    @Query("SELECT * FROM room_tenants WHERE id = :id LIMIT 1") suspend fun roomTenant(id: Long): RoomTenant?
    @Query("SELECT * FROM rent_payments WHERE tenantId = :tenantId ORDER BY paymentDate DESC, id DESC") suspend fun rentPayments(tenantId: Long): List<RentPayment>
    @Query("SELECT COALESCE(SUM(amount), 0) FROM rent_payments WHERE tenantId = :tenantId") suspend fun totalRentPaid(tenantId: Long): Double
    @Insert suspend fun addRentPayment(item: RentPayment): Long
    @Update suspend fun updateRentPayment(item: RentPayment)
    @Query("DELETE FROM rent_payments WHERE id = :paymentId")
    suspend fun deleteRentPayment(paymentId: Long)
    @Query("SELECT * FROM electricity_bills WHERE tenantId = :tenantId ORDER BY billDate DESC, id DESC") suspend fun rentalElectricityBills(tenantId: Long): List<RentalElectricityBill>
    @Insert suspend fun addRentalElectricityBill(item: RentalElectricityBill): Long
    @Update suspend fun updateRentalElectricityBill(item: RentalElectricityBill)
    @Query("DELETE FROM electricity_bills WHERE id = :billId") suspend fun deleteRentalElectricityBill(billId: Long): Int
    @Query("DELETE FROM electricity_payments WHERE billId = :billId") suspend fun deleteRentalElectricityPaymentsForBill(billId: Long): Int
    @Query("SELECT * FROM electricity_payments WHERE billId = :billId ORDER BY paymentDate DESC, id DESC") suspend fun rentalElectricityPayments(billId: Long): List<RentalElectricityPayment>
    @Insert suspend fun addRentalElectricityPayment(item: RentalElectricityPayment): Long
    @Update suspend fun updateRentalElectricityPayment(item: RentalElectricityPayment)
    @Query("DELETE FROM electricity_payments WHERE id = :paymentId") suspend fun deleteRentalElectricityPayment(paymentId: Long): Int
    @Query("DELETE FROM electricity_payments") suspend fun deleteAllRentalElectricityPayments()
    @Query("DELETE FROM electricity_bills") suspend fun deleteAllRentalElectricityBills()
    @Query("DELETE FROM rent_payments") suspend fun deleteAllRentPayments()
    @Query("DELETE FROM room_tenants") suspend fun deleteAllRoomTenants()
    @Query("DELETE FROM rental_rooms") suspend fun deleteAllRentalRooms()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRentalRooms(items: List<RentalRoom>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRoomTenants(items: List<RoomTenant>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRentPayments(items: List<RentPayment>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRentalElectricityBills(items: List<RentalElectricityBill>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreRentalElectricityPayments(items: List<RentalElectricityPayment>)

    @Query("SELECT * FROM products WHERE barcode = :barcode LIMIT 1")
    suspend fun findByBarcode(barcode: String): Product?

    @Query("SELECT * FROM products WHERE name LIKE '%' || :query || '%' OR barcode LIKE '%' || :query || '%' OR brand LIKE '%' || :query || '%' OR size LIKE '%' || :query || '%' ORDER BY name COLLATE NOCASE LIMIT 60")
    suspend fun searchProducts(query: String): List<Product>

    @Query("SELECT * FROM products ORDER BY name COLLATE NOCASE")
    suspend fun allProducts(): List<Product>

    @Query("SELECT barcode FROM products")
    suspend fun allBarcodes(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProduct(product: Product): Long

    @Query("UPDATE products SET stock = stock - :qty WHERE id = :productId AND stock >= :qty")
    suspend fun reduceStock(productId: Long, qty: Int): Int

    @Query("UPDATE products SET stock = stock + :qty WHERE id = :productId")
    suspend fun increaseStock(productId: Long, qty: Int): Int
    @Query("SELECT COUNT(*) FROM products WHERE id = :productId")
    suspend fun productExists(productId: Long): Int
    @Query("DELETE FROM products WHERE id = :productId")
    suspend fun deleteProduct(productId: Long): Int

    @Query("SELECT * FROM invoices ORDER BY createdAt DESC")
    suspend fun allInvoices(): List<Invoice>

    @Insert
    suspend fun saveInvoice(invoice: Invoice): Long

    @Update
    suspend fun updateInvoice(invoice: Invoice)
    @Query("SELECT * FROM invoice_items WHERE invoiceId = :invoiceId ORDER BY id")
    suspend fun invoiceItems(invoiceId: Long): List<InvoiceItem>
    @Query("DELETE FROM invoice_items WHERE invoiceId = :invoiceId")
    suspend fun deleteInvoiceItems(invoiceId: Long)
    @Query("DELETE FROM invoices WHERE id = :invoiceId")
    suspend fun deleteInvoice(invoiceId: Long): Int

    @Transaction
    suspend fun removeInvoiceAndRestoreStock(invoiceId: Long) {
        invoiceItems(invoiceId).forEach { increaseStock(it.productId, it.quantity) }
        deleteInvoiceItems(invoiceId); deleteInvoice(invoiceId)
    }
    @Transaction
    suspend fun replaceInvoiceAndAdjustStock(invoice: Invoice, newItems: List<InvoiceItem>) {
        invoiceItems(invoice.id).forEach { increaseStock(it.productId, it.quantity) }
        newItems.forEach { item ->
            if (item.productId > 0 && productExists(item.productId) > 0 && reduceStock(item.productId, item.quantity) == 0)
                throw IllegalStateException("Not enough stock for " + item.productName)
        }
        updateInvoice(invoice); deleteInvoiceItems(invoice.id); saveInvoiceItems(newItems)
    }

    @Insert
    suspend fun saveInvoiceItems(items: List<InvoiceItem>)

    @Query("SELECT * FROM invoice_items WHERE createdAt BETWEEN :from AND :to")
    suspend fun salesItems(from: Long, to: Long): List<InvoiceItem>

    @Query("SELECT * FROM expenses WHERE createdAt BETWEEN :from AND :to ORDER BY createdAt DESC")
    suspend fun expenses(from: Long, to: Long): List<ShopExpense>

    @Insert
    suspend fun addExpense(expense: ShopExpense): Long

    @Update
    suspend fun updateExpense(expense: ShopExpense)
    @Query("DELETE FROM expenses WHERE id = :expenseId")
    suspend fun deleteExpense(expenseId: Long): Int

    @Query("SELECT * FROM invoices WHERE createdAt BETWEEN :from AND :to ORDER BY createdAt DESC")
    suspend fun invoicesBetween(from: Long, to: Long): List<Invoice>

    @Query("SELECT * FROM wholesalers ORDER BY name COLLATE NOCASE")
    suspend fun allWholesalers(): List<Wholesaler>
    @Insert suspend fun addWholesaler(item: Wholesaler): Long
    @Update suspend fun updateWholesaler(item: Wholesaler)
    @Query("DELETE FROM wholesalers WHERE id = :id") suspend fun deleteWholesaler(id: Long): Int
    @Insert suspend fun addWholesalerPurchase(item: WholesalerPurchase): Long
    @Update suspend fun updateWholesalerPurchase(item: WholesalerPurchase)
    @Insert suspend fun addWholesalerPayment(item: WholesalerPayment): Long
    @Query("SELECT * FROM wholesaler_purchases WHERE wholesalerId = :supplierId ORDER BY purchaseDate DESC, id DESC") suspend fun wholesalerPurchases(supplierId: Long): List<WholesalerPurchase>
    @Query("SELECT * FROM wholesaler_payments WHERE wholesalerId = :supplierId ORDER BY paymentDate DESC, id DESC") suspend fun wholesalerPayments(supplierId: Long): List<WholesalerPayment>
    @Query("SELECT COALESCE(SUM(billAmount), 0) FROM wholesaler_purchases WHERE wholesalerId = :supplierId") suspend fun wholesalerPurchased(supplierId: Long): Double
    @Query("SELECT COALESCE(SUM(amount), 0) FROM wholesaler_payments WHERE wholesalerId = :supplierId") suspend fun wholesalerPaid(supplierId: Long): Double
    @Query("SELECT COALESCE(SUM(billAmount), 0) FROM wholesaler_purchases") suspend fun totalWholesalerPurchases(): Double
    @Query("SELECT COALESCE(SUM(amount), 0) FROM wholesaler_payments") suspend fun totalWholesalerPayments(): Double
    @Query("DELETE FROM wholesaler_purchases") suspend fun deleteAllWholesalerPurchases()
    @Query("DELETE FROM wholesaler_payments") suspend fun deleteAllWholesalerPayments()
    @Query("DELETE FROM wholesalers") suspend fun deleteAllWholesalers()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreWholesalers(items: List<Wholesaler>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreWholesalerPurchases(items: List<WholesalerPurchase>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreWholesalerPayments(items: List<WholesalerPayment>)

    @Query("SELECT * FROM hosiery_factories ORDER BY name COLLATE NOCASE") suspend fun allHosieryFactories(): List<HosieryFactory>
    @Insert suspend fun addHosieryFactory(item: HosieryFactory): Long
    @Insert suspend fun addHosieryFactoryBill(item: HosieryFactoryBill): Long
    @Update suspend fun updateHosieryFactoryBill(item: HosieryFactoryBill)
    @Insert suspend fun addHosieryFactoryPayment(item: HosieryFactoryPayment): Long
    @Query("SELECT * FROM hosiery_factory_bills WHERE factoryId = :id ORDER BY billDate DESC, id DESC") suspend fun hosieryFactoryBills(id: Long): List<HosieryFactoryBill>
    @Query("SELECT * FROM hosiery_factory_payments WHERE factoryId = :id ORDER BY paymentDate DESC, id DESC") suspend fun hosieryFactoryPayments(id: Long): List<HosieryFactoryPayment>
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_factory_bills WHERE factoryId = :id") suspend fun hosieryFactoryBilled(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_factory_payments WHERE factoryId = :id") suspend fun hosieryFactoryPaid(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_factory_bills") suspend fun totalHosieryFactoryBills(): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_factory_payments") suspend fun totalHosieryFactoryPayments(): Double
    @Query("SELECT * FROM hosiery_buyers ORDER BY name COLLATE NOCASE") suspend fun allHosieryBuyers(): List<HosieryBuyer>
    @Insert suspend fun addHosieryBuyer(item: HosieryBuyer): Long
    @Insert suspend fun addHosierySale(item: HosierySale): Long
    @Update suspend fun updateHosierySale(item: HosierySale)
    @Query("DELETE FROM hosiery_sales WHERE id = :id") suspend fun deleteHosierySale(id: Long): Int
    @Insert suspend fun addHosieryCollection(item: HosieryCollection): Long
    @Update suspend fun updateHosieryCollection(item: HosieryCollection)
    @Query("DELETE FROM hosiery_collections WHERE id = :id") suspend fun deleteHosieryCollection(id: Long): Int
    @Query("SELECT * FROM hosiery_sales WHERE buyerId = :id ORDER BY billDate DESC, id DESC") suspend fun hosierySales(id: Long): List<HosierySale>
    @Query("SELECT * FROM hosiery_collections WHERE buyerId = :id ORDER BY collectionDate DESC, id DESC") suspend fun hosieryCollections(id: Long): List<HosieryCollection>
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_sales WHERE buyerId = :id") suspend fun hosieryBuyerBilled(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount + discount),0) FROM hosiery_collections WHERE buyerId = :id") suspend fun hosieryBuyerCollected(id: Long): Double
    @Query("SELECT COALESCE(SUM(amount),0) FROM hosiery_sales") suspend fun totalHosierySales(): Double
    @Query("SELECT COALESCE(SUM(amount + discount),0) FROM hosiery_collections") suspend fun totalHosieryCollections(): Double
    @Query("DELETE FROM hosiery_factory_bills") suspend fun deleteAllHosieryFactoryBills()
    @Query("DELETE FROM hosiery_factory_payments") suspend fun deleteAllHosieryFactoryPayments()
    @Query("DELETE FROM hosiery_factories") suspend fun deleteAllHosieryFactories()
    @Query("DELETE FROM hosiery_sales") suspend fun deleteAllHosierySales()
    @Query("DELETE FROM hosiery_collections") suspend fun deleteAllHosieryCollections()
    @Query("DELETE FROM hosiery_buyers") suspend fun deleteAllHosieryBuyers()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosieryFactories(items: List<HosieryFactory>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosieryFactoryBills(items: List<HosieryFactoryBill>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosieryFactoryPayments(items: List<HosieryFactoryPayment>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosieryBuyers(items: List<HosieryBuyer>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosierySales(items: List<HosierySale>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun restoreHosieryCollections(items: List<HosieryCollection>)

    @Query("DELETE FROM invoice_items")
    suspend fun deleteAllInvoiceItems()

    @Query("DELETE FROM invoices")
    suspend fun deleteAllInvoices()

    @Query("DELETE FROM expenses")
    suspend fun deleteAllExpenses()

    @Query("DELETE FROM products")
    suspend fun deleteAllProducts()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreProducts(items: List<Product>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreInvoices(items: List<Invoice>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreInvoiceItems(items: List<InvoiceItem>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreExpenses(items: List<ShopExpense>)

    @Transaction
    suspend fun replaceAllData(products: List<Product>, invoices: List<Invoice>, items: List<InvoiceItem>, expenses: List<ShopExpense>, wholesalers: List<Wholesaler> = emptyList(), purchases: List<WholesalerPurchase> = emptyList(), payments: List<WholesalerPayment> = emptyList(), factories: List<HosieryFactory> = emptyList(), factoryBills: List<HosieryFactoryBill> = emptyList(), factoryPayments: List<HosieryFactoryPayment> = emptyList(), buyers: List<HosieryBuyer> = emptyList(), sales: List<HosierySale> = emptyList(), collections: List<HosieryCollection> = emptyList(), oilSuppliers: List<OilSupplier> = emptyList(), oilPurchases: List<OilPurchase> = emptyList(), oilSupplierPayments: List<OilSupplierPayment> = emptyList(), oilCustomers: List<OilCustomer> = emptyList(), oilSales: List<OilSale> = emptyList(), oilCollections: List<OilCollection> = emptyList(), oilReturns: List<OilReturn> = emptyList(), rentalRooms: List<RentalRoom> = emptyList(), roomTenants: List<RoomTenant> = emptyList(), rentPayments: List<RentPayment> = emptyList(), rentalBills: List<RentalElectricityBill> = emptyList(), rentalElectricityPayments: List<RentalElectricityPayment> = emptyList()) {
        deleteAllInvoiceItems()
        deleteAllInvoices()
        deleteAllExpenses()
        deleteAllWholesalerPurchases(); deleteAllWholesalerPayments(); deleteAllWholesalers()
        deleteAllHosieryFactoryBills(); deleteAllHosieryFactoryPayments(); deleteAllHosieryFactories()
        deleteAllHosierySales(); deleteAllHosieryCollections(); deleteAllHosieryBuyers()
        deleteAllOilPurchases(); deleteAllOilSupplierPayments(); deleteAllOilSuppliers(); deleteAllOilSales(); deleteAllOilCollections(); deleteAllOilReturns(); deleteAllOilCustomers()
        deleteAllRentalElectricityPayments(); deleteAllRentalElectricityBills(); deleteAllRentPayments(); deleteAllRoomTenants(); deleteAllRentalRooms()
        deleteAllProducts()
        if (products.isNotEmpty()) restoreProducts(products)
        if (invoices.isNotEmpty()) restoreInvoices(invoices)
        if (items.isNotEmpty()) restoreInvoiceItems(items)
        if (expenses.isNotEmpty()) restoreExpenses(expenses)
        if (wholesalers.isNotEmpty()) restoreWholesalers(wholesalers)
        if (purchases.isNotEmpty()) restoreWholesalerPurchases(purchases)
        if (payments.isNotEmpty()) restoreWholesalerPayments(payments)
        if (factories.isNotEmpty()) restoreHosieryFactories(factories)
        if (factoryBills.isNotEmpty()) restoreHosieryFactoryBills(factoryBills)
        if (factoryPayments.isNotEmpty()) restoreHosieryFactoryPayments(factoryPayments)
        if (buyers.isNotEmpty()) restoreHosieryBuyers(buyers)
        if (sales.isNotEmpty()) restoreHosierySales(sales)
        if (collections.isNotEmpty()) restoreHosieryCollections(collections)
        if (oilSuppliers.isNotEmpty()) restoreOilSuppliers(oilSuppliers)
        if (oilPurchases.isNotEmpty()) restoreOilPurchases(oilPurchases)
        if (oilSupplierPayments.isNotEmpty()) restoreOilSupplierPayments(oilSupplierPayments)
        if (oilCustomers.isNotEmpty()) restoreOilCustomers(oilCustomers)
        if (oilSales.isNotEmpty()) restoreOilSales(oilSales)
        if (oilCollections.isNotEmpty()) restoreOilCollections(oilCollections)
        if (oilReturns.isNotEmpty()) restoreOilReturns(oilReturns)
        if (rentalRooms.isNotEmpty()) restoreRentalRooms(rentalRooms)
        if (roomTenants.isNotEmpty()) restoreRoomTenants(roomTenants)
        if (rentPayments.isNotEmpty()) restoreRentPayments(rentPayments)
        if (rentalBills.isNotEmpty()) restoreRentalElectricityBills(rentalBills)
        if (rentalElectricityPayments.isNotEmpty()) restoreRentalElectricityPayments(rentalElectricityPayments)
    }
}

@Database(entities = [Product::class, Invoice::class, InvoiceItem::class, ShopExpense::class, Wholesaler::class, WholesalerPurchase::class, WholesalerPayment::class, HosieryFactory::class, HosieryFactoryBill::class, HosieryFactoryPayment::class, HosieryBuyer::class, HosierySale::class, HosieryCollection::class, RentalRoom::class, RoomTenant::class, RentPayment::class, RentalElectricityBill::class, RentalElectricityPayment::class, OilSupplier::class, OilPurchase::class, OilSupplierPayment::class, OilCustomer::class, OilSale::class, OilCollection::class, OilReturn::class], version = 15, exportSchema = false)
abstract class ShopDatabase : RoomDatabase() {
    abstract fun dao(): ShopDao

    companion object {
        @Volatile private var INSTANCE: ShopDatabase? = null
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN imagePath TEXT")
            }
        }
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS invoice_items (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    invoiceId INTEGER NOT NULL, createdAt INTEGER NOT NULL,
                    productId INTEGER NOT NULL, barcode TEXT NOT NULL,
                    productName TEXT NOT NULL, size TEXT NOT NULL,
                    quantity INTEGER NOT NULL, sellingPrice REAL NOT NULL,
                    purchasePrice REAL NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_invoice_items_invoiceId ON invoice_items(invoiceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_invoice_items_createdAt ON invoice_items(createdAt)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS expenses (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    createdAt INTEGER NOT NULL, title TEXT NOT NULL,
                    amount REAL NOT NULL, note TEXT NOT NULL)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_expenses_createdAt ON expenses(createdAt)")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS wholesalers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS wholesaler_purchases (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, wholesalerId INTEGER NOT NULL, purchaseDate INTEGER NOT NULL, billAmount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wholesaler_purchases_wholesalerId ON wholesaler_purchases(wholesalerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wholesaler_purchases_purchaseDate ON wholesaler_purchases(purchaseDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS wholesaler_payments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, wholesalerId INTEGER NOT NULL, paymentDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wholesaler_payments_wholesalerId ON wholesaler_payments(wholesalerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wholesaler_payments_paymentDate ON wholesaler_payments(paymentDate)")
            }
        }
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE wholesaler_purchases ADD COLUMN photoPathsJson TEXT NOT NULL DEFAULT '[]'")
            }
        }
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_factories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_factory_bills (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, factoryId INTEGER NOT NULL, billDate INTEGER NOT NULL, amount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_factory_bills_factoryId ON hosiery_factory_bills(factoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_factory_bills_billDate ON hosiery_factory_bills(billDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_factory_payments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, factoryId INTEGER NOT NULL, paymentDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_factory_payments_factoryId ON hosiery_factory_payments(factoryId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_factory_payments_paymentDate ON hosiery_factory_payments(paymentDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_buyers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_sales (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, buyerId INTEGER NOT NULL, billDate INTEGER NOT NULL, amount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_sales_buyerId ON hosiery_sales(buyerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_sales_billDate ON hosiery_sales(billDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS hosiery_collections (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, buyerId INTEGER NOT NULL, collectionDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_collections_buyerId ON hosiery_collections(buyerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hosiery_collections_collectionDate ON hosiery_collections(collectionDate)")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE oil_supplier_payments ADD COLUMN rebateAmount REAL NOT NULL DEFAULT 0.0")
            }
        }
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_returns (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, returnDate INTEGER NOT NULL, amount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL, returnType TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_returns_customerId ON oil_returns(customerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_returns_returnDate ON oil_returns(returnDate)")
            }
        }
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE oil_purchases ADD COLUMN purchaseType TEXT NOT NULL DEFAULT 'Bill'")
                db.execSQL("ALTER TABLE oil_supplier_payments ADD COLUMN paymentType TEXT NOT NULL DEFAULT 'Bill'")
            }
        }
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE oil_collections ADD COLUMN collectionType TEXT NOT NULL DEFAULT 'Cash'")
            }
        }
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE oil_sales ADD COLUMN saleType TEXT NOT NULL DEFAULT 'Bill'")
            }
        }
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_suppliers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_purchases (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, supplierId INTEGER NOT NULL, purchaseDate INTEGER NOT NULL, amount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_purchases_supplierId ON oil_purchases(supplierId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_purchases_purchaseDate ON oil_purchases(purchaseDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_supplier_payments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, supplierId INTEGER NOT NULL, paymentDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_supplier_payments_supplierId ON oil_supplier_payments(supplierId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_supplier_payments_paymentDate ON oil_supplier_payments(paymentDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_customers (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_sales (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, saleDate INTEGER NOT NULL, amount REAL NOT NULL, billNumber TEXT NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_sales_customerId ON oil_sales(customerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_sales_saleDate ON oil_sales(saleDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS oil_collections (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, collectionDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_collections_customerId ON oil_collections(customerId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_oil_collections_collectionDate ON oil_collections(collectionDate)")
            }
        }
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE hosiery_collections ADD COLUMN discount REAL NOT NULL DEFAULT 0.0")
            }
        }
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE electricity_bills ADD COLUMN previousBalance REAL NOT NULL DEFAULT 0.0")
            }
        }
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS rental_rooms (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, roomName TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS room_tenants (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, roomId INTEGER NOT NULL, name TEXT NOT NULL, phone TEXT NOT NULL, address TEXT NOT NULL, idProofPath TEXT, monthlyRent REAL NOT NULL, persons INTEGER NOT NULL, startDate INTEGER NOT NULL, endDate INTEGER, notes TEXT NOT NULL, active INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_room_tenants_roomId ON room_tenants(roomId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_room_tenants_startDate ON room_tenants(startDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS rent_payments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, tenantId INTEGER NOT NULL, paymentDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_rent_payments_tenantId ON rent_payments(tenantId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_rent_payments_paymentDate ON rent_payments(paymentDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS electricity_bills (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, tenantId INTEGER NOT NULL, billDate INTEGER NOT NULL, previousReading REAL NOT NULL, currentReading REAL NOT NULL, units REAL NOT NULL, amount REAL NOT NULL, manualAmount INTEGER NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_electricity_bills_tenantId ON electricity_bills(tenantId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_electricity_bills_billDate ON electricity_bills(billDate)")
                db.execSQL("CREATE TABLE IF NOT EXISTS electricity_payments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, billId INTEGER NOT NULL, paymentDate INTEGER NOT NULL, amount REAL NOT NULL, note TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_electricity_payments_billId ON electricity_payments(billId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_electricity_payments_paymentDate ON electricity_payments(paymentDate)")
            }
        }
        fun get(context: Context): ShopDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext, ShopDatabase::class.java, "gulati_footwear.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15).build().also { INSTANCE = it }
            }
    }
}
