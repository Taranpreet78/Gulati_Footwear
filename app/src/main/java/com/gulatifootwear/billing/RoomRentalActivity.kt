package com.gulatifootwear.billing

import android.app.DatePickerDialog
import android.graphics.Color
import android.os.Bundle
import android.net.Uri
import java.io.File
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class RoomRentalActivity : AppCompatActivity() {
    private lateinit var dao: ShopDao
    private lateinit var body: LinearLayout
    private var currentBackAction: (() -> Unit)? = null
    private val fmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    private var proofFile: File? = null
    private var proofResult: ((String?) -> Unit)? = null
    private val proofCamera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = proofFile; proofFile = null
        proofResult?.invoke(if (ok && file != null && file.isFile) file.absolutePath else null)
        proofResult = null
    }
    private fun money(v: Double) = "₹" + String.format(Locale("en","IN"), "%,.2f", v)
    private fun label(v: String, size: Float = 14f) = TextView(this).apply { text=v; textSize=size; setTextColor(Color.DKGRAY); setPadding(4,7,4,7) }
    private fun field(h: String, v: String = "", numeric: Boolean = false) = EditText(this).apply { hint=h; setText(v); textSize=16f; inputType=if(numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val action=currentBackAction
        if(action!=null) action() else super.onBackPressed()
    }
    private fun screen(title: String, back: (() -> Unit)? = null) {
        currentBackAction=back
        val page=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(245,247,243)) }
        val head=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(12,12,12,12); setBackgroundColor(Color.rgb(24,65,51)) }
        if(back!=null) head.addView(TextView(this).apply { text="‹"; textSize=30f; setTextColor(Color.WHITE); setOnClickListener { back() } })
        head.addView(TextView(this).apply { text=title; textSize=19f; setTextColor(Color.WHITE); setPadding(12,0,0,0) })
        page.addView(head)
        val scroll=ScrollView(this); body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(14,14,14,24) }; scroll.addView(body)
        page.addView(scroll,LinearLayout.LayoutParams(-1,0,1f)); setContentView(page)
    }
    private fun button(v:String, fn:()->Unit) { body.addView(Button(this).apply { text=v; setOnClickListener { fn() } }) }
    private fun smallActionButton(v:String, fn:()->Unit) = Button(this).apply {
        text=v
        textSize=12f
        val density=resources.displayMetrics.density
        minHeight=(52*density).toInt()
        minimumHeight=(52*density).toInt()
        setPadding((16*density).toInt(),(9*density).toInt(),(16*density).toInt(),(9*density).toInt())
        minimumWidth=(76*density).toInt()
        setTextColor(Color.WHITE)
        val actionColor=if(v.contains("Delete",ignoreCase=true)) Color.rgb(198,55,55) else Color.rgb(38,112,184)
        backgroundTintList=android.content.res.ColorStateList.valueOf(actionColor)
        setOnClickListener { fn() }
    }
    private fun pendingLabel(v:String) = TextView(this).apply {
        text=v; textSize=17f; setTextColor(Color.RED)
        setTypeface(null,android.graphics.Typeface.BOLD); setPadding(4,7,4,7)
    }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); dao=ShopDatabase.get(this).dao(); showRooms() }

    private fun rentCycleStart(t: RoomTenant, monthOffset: Int): Calendar {
        val c=Calendar.getInstance().apply { timeInMillis=t.startDate }
        val originalDay=c.get(Calendar.DAY_OF_MONTH)
        c.set(Calendar.DAY_OF_MONTH,1)
        c.add(Calendar.MONTH,monthOffset)
        c.set(Calendar.DAY_OF_MONTH,minOf(originalDay,c.getActualMaximum(Calendar.DAY_OF_MONTH)))
        return c
    }
    private fun rentCycles(t: RoomTenant, asOf: Long = System.currentTimeMillis()): List<Pair<Long,Long>> {
        val effectiveEnd=minOf(asOf,t.endDate ?: asOf)
        if(effectiveEnd<t.startDate) return emptyList()
        val result=mutableListOf<Pair<Long,Long>>()
        var month=0
        while(month<1200) {
            val start=rentCycleStart(t,month).timeInMillis
            if(start>effectiveEnd) break
            val next=rentCycleStart(t,month+1).timeInMillis
            result.add(start to (next-1))
            month++
        }
        return result
    }
    private fun rentAccrued(t: RoomTenant, asOf: Long = System.currentTimeMillis()): Double =
        rentCycles(t,asOf).size*t.monthlyRent

    private fun addPendingRentTable(t: RoomTenant, payments: List<RentPayment>) {
        val cycles=rentCycles(t)
        var paidAvailable=payments.sumOf { it.amount }.coerceAtLeast(0.0)
        val pending=cycles.mapNotNull { cycle ->
            val paidForCycle=minOf(t.monthlyRent,paidAvailable).coerceAtLeast(0.0)
            paidAvailable=(paidAvailable-paidForCycle).coerceAtLeast(0.0)
            val due=(t.monthlyRent-paidForCycle).coerceAtLeast(0.0)
            if(due<=0.009) null else Triple(cycle,due,paidForCycle)
        }
        body.addView(label("MONTH-WISE PENDING RENT",16f))
        if(pending.isEmpty()) {
            body.addView(label("No pending rent. All accrued months are paid."))
            return
        }
        val table=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); setPadding(6,6,6,6) }
        fun tableRow(values: List<String>, header: Boolean=false) {
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL
                setBackgroundColor(if(header) Color.rgb(232,238,234) else Color.WHITE)
                setPadding(2,8,2,8)
            }
            val weights=listOf(2.25f,1f,1f,1f)
            values.forEachIndexed { i,value ->
                row.addView(TextView(this).apply {
                    text=value; textSize=if(header) 11f else 12f
                    setTextColor(if(header) Color.rgb(24,65,51) else Color.DKGRAY)
                    if(header) setTypeface(null,android.graphics.Typeface.BOLD)
                    gravity=if(i==0) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
                    setPadding(3,2,3,2)
                },LinearLayout.LayoutParams(0,-2,weights[i]))
            }
            table.addView(row)
            table.addView(View(this).apply { setBackgroundColor(Color.LTGRAY) },LinearLayout.LayoutParams(-1,1))
        }
        tableRow(listOf("Rent period","Rent","Paid","Pending"),true)
        pending.forEach { (cycle,due,paid) ->
            val period=fmt.format(Date(cycle.first))+" - "+fmt.format(Date(cycle.second))
            tableRow(listOf(period,money(t.monthlyRent),money(paid),money(due)))
        }
        tableRow(listOf("TOTAL","","",money(pending.sumOf { it.second })),true)
        val horizontal=HorizontalScrollView(this).apply { isFillViewport=true; addView(table,android.view.ViewGroup.LayoutParams(600,-2)) }
        body.addView(horizontal,LinearLayout.LayoutParams(-1,-2))
    }
    private fun showRooms() { lifecycleScope.launch {
        val rooms=withContext(Dispatchers.IO){dao.allRentalRooms()}; val tenants=withContext(Dispatchers.IO){dao.activeRoomTenants()}; val allTenants=withContext(Dispatchers.IO){rooms.flatMap { dao.tenantsForRoom(it.id) }}
        var rentDue=0.0; var rentPaid=0.0; var powerDue=0.0; var powerPaid=0.0
        withContext(Dispatchers.IO) { allTenants.forEach { t -> rentDue+=rentAccrued(t); rentPaid+=dao.totalRentPaid(t.id); val latest=dao.rentalElectricityBills(t.id).firstOrNull(); if(latest!=null){ powerDue+=latest.amount; powerPaid+=dao.rentalElectricityPayments(latest.id).sumOf { it.amount } } } }
        screen("Room Rental Management")
        body.addView(pendingLabel("TOTAL PENDING RENT: "+money((rentDue-rentPaid).coerceAtLeast(0.0))))
        body.addView(pendingLabel("TOTAL PENDING ELECTRICITY: "+money((powerDue-powerPaid).coerceAtLeast(0.0))))
        button("+ Add room") { roomDialog() }
        rooms.forEach { room ->
            val t=tenants.firstOrNull { it.roomId==room.id }
            val card=LinearLayout(this@RoomRentalActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(12,10,12,10); setBackgroundColor(Color.WHITE) }
            card.addView(label(room.roomName,18f))
            if(t==null) { card.addView(label("Vacant")); card.addView(Button(this@RoomRentalActivity).apply { text="Add tenant"; setOnClickListener { tenantDialog(room) } }) }
            else {
                val paid=withContext(Dispatchers.IO){dao.totalRentPaid(t.id)}
                val bills=withContext(Dispatchers.IO){dao.rentalElectricityBills(t.id)}
                var ep=0.0; withContext(Dispatchers.IO){bills.forEach { ep+=dao.rentalElectricityPayments(it.id).sumOf { p->p.amount } }}
                card.addView(label(t.name+" • "+t.phone))
                card.addView(label("Monthly rent: "+money(t.monthlyRent)+" • Rent pending: "+money((rentAccrued(t)-paid).coerceAtLeast(0.0))))
                val latestBill=bills.firstOrNull(); val latestPaid=latestBill?.let{bill->withContext(Dispatchers.IO){dao.rentalElectricityPayments(bill.id).sumOf{it.amount}}} ?: 0.0; card.addView(label("Electricity pending: "+money(((latestBill?.amount ?: 0.0)-latestPaid).coerceAtLeast(0.0))))
                card.addView(Button(this@RoomRentalActivity).apply { text="Open tenant account"; setOnClickListener { tenantAccount(room,t) } })
            }
            val previous=allTenants.filter { it.roomId==room.id && !it.active }
            if(previous.isNotEmpty()) card.addView(Button(this@RoomRentalActivity).apply { text="Previous tenants ("+previous.size+")"; setOnClickListener { tenantHistory(room,previous) } })
            card.addView(Button(this@RoomRentalActivity).apply { text="Rename room"; setOnClickListener { roomDialog(room) } })
            body.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=10 })
        }
    } }
    private fun tenantHistory(room:RentalRoom, list:List<RoomTenant>) {
        screen(room.roomName+" • Previous tenants"){showRooms()}
        list.forEach { t ->
            body.addView(label(t.name+" • "+t.phone+"\nJoined: "+fmt.format(Date(t.startDate))+"\nLeft: "+(t.endDate?.let{fmt.format(Date(it))} ?: "—")+"\nMonthly rent: "+money(t.monthlyRent)))
            button("Open previous tenant ledger") { tenantAccount(room,t) }
        }
    }
    private fun roomDialog(old: RentalRoom?=null) {
        val e=field("Room name / number",old?.roomName ?: "")
        AlertDialog.Builder(this).setTitle(if(old==null) "Add room" else "Rename room").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ ->
            val v=e.text.toString().trim(); if(v.isBlank()) return@setPositiveButton
            lifecycleScope.launch(Dispatchers.IO) { if(old==null) dao.addRentalRoom(RentalRoom(roomName=v)) else dao.updateRentalRoom(old.copy(roomName=v)); withContext(Dispatchers.Main){showRooms()} }
        }.show()
    }
    private fun tenantDialog(room:RentalRoom,old:RoomTenant?=null) {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(16,4,16,4) }
        val n=field("Tenant name",old?.name ?: ""); val ph=field("Phone",old?.phone ?: "",true); val ad=field("Address",old?.address ?: "")
        val rent=field("Monthly rent ₹",old?.monthlyRent?.toString() ?: "",true); val persons=field("Number of persons",(old?.persons ?: 1).toString(),true); val note=field("Other rent details",old?.notes ?: "")
        var joined=old?.startDate ?: System.currentTimeMillis()
        var proofPath=old?.idProofPath
        val date=Button(this).apply { text="Joining date: "+fmt.format(Date(joined)); setOnClickListener { val c=Calendar.getInstance().apply{timeInMillis=joined}; DatePickerDialog(this@RoomRentalActivity,{_,y,m,d-> joined=Calendar.getInstance().apply{set(y,m,d,12,0,0)}.timeInMillis; text="Joining date: "+fmt.format(Date(joined))},c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show() } }
        listOf(n,ph,ad,rent,persons,date,note).forEach { box.addView(it) }
        val proofButton=Button(this).apply { text=if(proofPath.isNullOrBlank()) "Capture tenant ID proof" else "ID proof saved • Capture again" }
        proofButton.setOnClickListener {
            try {
                val dir=File(filesDir,"rental_id_proofs").apply{mkdirs()}
                val file=File(dir,"tenant_proof_"+System.currentTimeMillis()+".jpg"); proofFile=file
                proofResult={p->if(p!=null){proofPath=p;proofButton.text="ID proof saved • Capture again"}}
                proofCamera.launch(FileProvider.getUriForFile(this,"$packageName.fileprovider",file))
            } catch(e:Exception) { Toast.makeText(this,"Camera unavailable: "+e.message,Toast.LENGTH_LONG).show() }
        }
        box.addView(proofButton)
        AlertDialog.Builder(this).setTitle("Tenant details • "+room.roomName).setView(ScrollView(this).apply{addView(box)}).setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
            val amount=rent.text.toString().toDoubleOrNull() ?: 0.0
            if(n.text.isBlank()||amount<=0){Toast.makeText(this,"Enter tenant name and valid rent",Toast.LENGTH_LONG).show();return@setPositiveButton}
            val t=RoomTenant(id=old?.id ?: 0,roomId=room.id,name=n.text.toString(),phone=ph.text.toString(),address=ad.text.toString(),idProofPath=proofPath,monthlyRent=amount,persons=persons.text.toString().toIntOrNull() ?: 1,startDate=joined,notes=note.text.toString())
            lifecycleScope.launch(Dispatchers.IO){if(old==null)dao.addRoomTenant(t) else dao.updateRoomTenant(t);withContext(Dispatchers.Main){showRooms()}}
        }.show()
    }
    private fun tenantAccount(room:RentalRoom,t:RoomTenant) { lifecycleScope.launch {
        val pays=withContext(Dispatchers.IO){dao.rentPayments(t.id)}; val bills=withContext(Dispatchers.IO){dao.rentalElectricityBills(t.id)}
        val rentPaid=pays.sumOf{it.amount}; var elecPaid=0.0
        withContext(Dispatchers.IO){bills.forEach{b->elecPaid+=dao.rentalElectricityPayments(b.id).sumOf{it.amount}}}
        screen(room.roomName+" • "+t.name){showRooms()}
        body.addView(label("Phone: "+t.phone+"\nAddress: "+t.address+"\nPersons: "+t.persons+"\nJoining date: "+fmt.format(Date(t.startDate))+"\nMonthly rent: "+money(t.monthlyRent)))
        body.addView(label("Rent accrued: "+money(rentAccrued(t))+"\nRent received: "+money(rentPaid),16f))
        body.addView(pendingLabel("RENT PENDING: "+money((rentAccrued(t)-rentPaid).coerceAtLeast(0.0))))
        addPendingRentTable(t,pays)
        button("+ Record rent payment"){rentPayment(t)}
        val latestElectricityBill=bills.maxWithOrNull(compareBy<RentalElectricityBill>{it.billDate}.thenBy{it.id})
        val latestElectricityPaid=latestElectricityBill?.let{bill->withContext(Dispatchers.IO){dao.rentalElectricityPayments(bill.id).sumOf{it.amount}}} ?: 0.0
        val electricityPending=(latestElectricityBill?.amount ?: 0.0)-latestElectricityPaid
        val electricityCard=LinearLayout(this@RoomRentalActivity).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(14,12,14,12)
            setBackgroundColor(Color.WHITE)
        }
        electricityCard.addView(label("ELECTRICITY BILL ACCOUNT",17f))
        electricityCard.addView(label("Latest total bill: "+money(latestElectricityBill?.amount ?: 0.0)+"\nPaid against latest bill: "+money(latestElectricityPaid),15f))
        electricityCard.addView(pendingLabel("CURRENT ELECTRICITY PENDING: "+money(electricityPending.coerceAtLeast(0.0))))
        electricityCard.addView(label("Bill records (saved separately)",13f))
        if(bills.isEmpty()) electricityCard.addView(label("No electricity bill recorded yet. Add your first reading below.",13f))
        bills.sortedWith(compareByDescending<RentalElectricityBill>{it.billDate}.thenByDescending{it.id}).forEach{bill->
            val billPayments=withContext(Dispatchers.IO){dao.rentalElectricityPayments(bill.id)}
            val paid=billPayments.sumOf{it.amount}
            val usageAmount=(bill.amount-bill.previousBalance).coerceAtLeast(0.0)
            electricityCard.addView(View(this@RoomRentalActivity).apply{setBackgroundColor(Color.LTGRAY)},LinearLayout.LayoutParams(-1,1))
            electricityCard.addView(label("Bill • "+fmt.format(Date(bill.billDate))+
                "\nReading: "+bill.previousReading+" → "+bill.currentReading+" ("+bill.units+" units)"+
                "\nCurrent charges: "+money(usageAmount)+" • Previous balance: "+money(bill.previousBalance)+
                "\nTotal bill: "+money(bill.amount)+" • Paid: "+money(paid),13f))
            if(bill.id==latestElectricityBill?.id) electricityCard.addView(pendingLabel("Current bill pending: "+money((bill.amount-paid).coerceAtLeast(0.0)))) else electricityCard.addView(label("Previous bill record • remaining amount carried forward: "+money((bill.amount-paid).coerceAtLeast(0.0)),12f))
            val billActions=LinearLayout(this@RoomRentalActivity).apply {
                orientation=LinearLayout.HORIZONTAL
                gravity=Gravity.CENTER_VERTICAL
            }
            billActions.addView(smallActionButton("Edit bill"){electricityBill(t,bill)},LinearLayout.LayoutParams(0,-2,1f))
            billActions.addView(smallActionButton("Delete bill"){
                AlertDialog.Builder(this@RoomRentalActivity)
                    .setTitle("Delete electricity bill?")
                    .setMessage("Delete this electricity bill dated "+fmt.format(Date(bill.billDate))+"? All payments recorded against this bill will also be deleted.")
                    .setNegativeButton("No",null)
                    .setPositiveButton("Yes"){_,_->
                        lifecycleScope.launch(Dispatchers.IO) {
                            dao.deleteRentalElectricityPaymentsForBill(bill.id)
                            dao.deleteRentalElectricityBill(bill.id)
                            withContext(Dispatchers.Main){tenantAccountRefresh(t)}
                        }
                    }.show()
            },LinearLayout.LayoutParams(0,-2,1f))
            electricityCard.addView(billActions)
            billPayments.forEach { ep ->
                val paymentRow=LinearLayout(this@RoomRentalActivity).apply {
                    orientation=LinearLayout.HORIZONTAL
                    gravity=Gravity.CENTER_VERTICAL
                    setPadding(0,2,0,2)
                }
                paymentRow.addView(TextView(this@RoomRentalActivity).apply {
                    text="Payment • "+fmt.format(Date(ep.paymentDate))+" • "+money(ep.amount)
                    textSize=12f
                    setTextColor(Color.DKGRAY)
                    setPadding(4,6,4,6)
                },LinearLayout.LayoutParams(0,-2,1f))
                paymentRow.addView(smallActionButton("Edit"){editElectricityPayment(bill,ep)},LinearLayout.LayoutParams(-2,-2))
                paymentRow.addView(smallActionButton("Delete"){
                    AlertDialog.Builder(this@RoomRentalActivity).setTitle("Delete electricity payment?")
                        .setMessage("Delete payment of "+money(ep.amount)+" dated "+fmt.format(Date(ep.paymentDate))+"?")
                        .setNegativeButton("No",null).setPositiveButton("Yes"){_,_->
                            lifecycleScope.launch(Dispatchers.IO){dao.deleteRentalElectricityPayment(ep.id);withContext(Dispatchers.Main){tenantAccountRefresh(t)}}
                        }.show()
                },LinearLayout.LayoutParams(-2,-2))
                electricityCard.addView(paymentRow)
                if(ep.note.isNotBlank()) electricityCard.addView(label(ep.note,11f))
            }
        }
        if(latestElectricityBill!=null) {
            Button(this@RoomRentalActivity).apply {
                text="Add electricity payment"
                setOnClickListener { electricityPayment(latestElectricityBill) }
            }.also{electricityCard.addView(it)}
        }
        body.addView(electricityCard,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=10})
        button("+ Add electricity bill"){electricityBill(t)}
        pays.forEach{payment ->
            val paymentRow=LinearLayout(this@RoomRentalActivity).apply {
                orientation=LinearLayout.HORIZONTAL
                gravity=Gravity.CENTER_VERTICAL
                setPadding(0,2,0,2)
            }
            paymentRow.addView(TextView(this@RoomRentalActivity).apply {
                text="Rent payment • "+fmt.format(Date(payment.paymentDate))+" • "+money(payment.amount)
                textSize=12f
                setTextColor(Color.DKGRAY)
                setPadding(4,6,4,6)
            },LinearLayout.LayoutParams(0,-2,1f))
            paymentRow.addView(smallActionButton("Edit"){editRentPayment(t,payment)},LinearLayout.LayoutParams(-2,-2))
            paymentRow.addView(smallActionButton("Delete"){
                AlertDialog.Builder(this@RoomRentalActivity)
                    .setTitle("Delete rent payment?")
                    .setMessage("Delete this payment of "+money(payment.amount)+" dated "+fmt.format(Date(payment.paymentDate))+"? The rent balance will be recalculated.")
                    .setNegativeButton("No",null)
                    .setPositiveButton("Yes"){_,_->
                        lifecycleScope.launch(Dispatchers.IO) {
                            dao.deleteRentPayment(payment.id)
                            withContext(Dispatchers.Main){tenantAccountRefresh(t)}
                        }
                    }.show()
            },LinearLayout.LayoutParams(-2,-2))
            body.addView(paymentRow)
            if(payment.note.isNotBlank()) body.addView(label(payment.note,11f))
        }
        button("Edit tenant details"){tenantDialog(room,t)}
        button("Tenant moved out"){AlertDialog.Builder(this@RoomRentalActivity).setTitle("Confirm tenant moved out").setMessage("Are you sure you want to mark this tenant as moved out? Tenant history and payments will be kept.").setNegativeButton("No",null).setPositiveButton("Yes"){_,_->DatePickerDialog(this@RoomRentalActivity,{_,y,m,d->val end=Calendar.getInstance().apply{set(y,m,d,12,0,0)}.timeInMillis;lifecycleScope.launch(Dispatchers.IO){dao.updateRoomTenant(t.copy(active=false,endDate=end));withContext(Dispatchers.Main){showRooms()}}},Calendar.getInstance().get(Calendar.YEAR),Calendar.getInstance().get(Calendar.MONTH),Calendar.getInstance().get(Calendar.DAY_OF_MONTH)).show()}.show()}
    } }
    private fun editRentPayment(t:RoomTenant,payment:RentPayment){
        val amount=field("Amount received ₹",payment.amount.toString(),true)
        val modes=listOf("Cash","UPI","Bank transfer","Cheque","Other")
        val savedMode=payment.note.substringAfter("Mode: ","").substringBefore(" •")
        val mode=Spinner(this).apply {
            adapter=ArrayAdapter(this@RoomRentalActivity,android.R.layout.simple_spinner_item,modes).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(modes.indexOf(savedMode).takeIf{it>=0} ?: 0)
        }
        var paymentDate=payment.paymentDate
        val dateButton=Button(this).apply {
            text="Payment date: "+fmt.format(Date(paymentDate))
            setOnClickListener {
                val c=Calendar.getInstance().apply{timeInMillis=paymentDate}
                DatePickerDialog(this@RoomRentalActivity,{_,y,m,d->
                    paymentDate=Calendar.getInstance().apply{set(y,m,d,12,0,0);set(Calendar.MILLISECOND,0)}.timeInMillis
                    text="Payment date: "+fmt.format(Date(paymentDate))
                },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val reference=field("Transaction ID / cheque number (optional)",payment.note.substringAfter("Reference: ","").substringBefore(" •"))
        val remarks=field("Remarks / other details (optional)",payment.note.substringAfter("Remarks: ",""))
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(12,4,12,4)
            addView(label("Payment amount"));addView(amount)
            addView(label("Payment date"));addView(dateButton)
            addView(label("Payment method"));addView(mode)
            addView(label("Reference number"));addView(reference)
            addView(label("Remarks"));addView(remarks)
        }
        AlertDialog.Builder(this).setTitle("Edit rent payment")
            .setView(ScrollView(this).apply{addView(box)})
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Update"){_,_->
                val value=amount.text.toString().toDoubleOrNull()?:0.0
                if(value<=0){Toast.makeText(this,"Enter a valid payment amount",Toast.LENGTH_LONG).show();return@setPositiveButton}
                val details=buildList {
                    add("Mode: "+mode.selectedItem.toString())
                    if(reference.text.toString().isNotBlank()) add("Reference: "+reference.text.toString().trim())
                    if(remarks.text.toString().isNotBlank()) add("Remarks: "+remarks.text.toString().trim())
                }.joinToString(" • ")
                lifecycleScope.launch(Dispatchers.IO){
                    dao.updateRentPayment(payment.copy(paymentDate=paymentDate,amount=value,note=details))
                    withContext(Dispatchers.Main){tenantAccountRefresh(t)}
                }
            }.show()
    }
    private fun rentPayment(t:RoomTenant){
        val amount=field("Amount received ₹","",true)
        val modes=listOf("Cash","UPI","Bank transfer","Cheque","Other")
        val mode=Spinner(this).apply {
            adapter=ArrayAdapter(this@RoomRentalActivity,android.R.layout.simple_spinner_item,modes).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        }
        var paymentDate=Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY,12); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0)
        }.timeInMillis
        val dateButton=Button(this).apply {
            text="Payment date: "+fmt.format(Date(paymentDate))
            setOnClickListener {
                val c=Calendar.getInstance().apply { timeInMillis=paymentDate }
                DatePickerDialog(this@RoomRentalActivity,{_,year,month,day->
                    paymentDate=Calendar.getInstance().apply {
                        set(year,month,day,12,0,0); set(Calendar.MILLISECOND,0)
                    }.timeInMillis
                    text="Payment date: "+fmt.format(Date(paymentDate))
                },c.get(Calendar.YEAR),c.get(Calendar.MONTH),c.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val reference=field("Transaction ID / cheque number (optional)")
        val remarks=field("Remarks / other details (optional)")
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(12,4,12,4)
            addView(label("Payment amount"))
            addView(amount)
            addView(label("Payment date"))
            addView(dateButton)
            addView(label("Payment method"))
            addView(mode)
            addView(label("Reference number"))
            addView(reference)
            addView(label("Remarks"))
            addView(remarks)
        }
        AlertDialog.Builder(this).setTitle("Rent payment").setView(ScrollView(this).apply{addView(box)})
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save"){_,_->
                val value=amount.text.toString().toDoubleOrNull()?:0.0
                if(value<=0){
                    Toast.makeText(this,"Enter a valid payment amount",Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val details=buildList {
                    add("Mode: "+mode.selectedItem.toString())
                    if(reference.text.toString().isNotBlank()) add("Reference: "+reference.text.toString().trim())
                    if(remarks.text.toString().isNotBlank()) add("Remarks: "+remarks.text.toString().trim())
                }.joinToString(" • ")
                lifecycleScope.launch(Dispatchers.IO){
                    dao.addRentPayment(RentPayment(tenantId=t.id,paymentDate=paymentDate,amount=value,note=details))
                    withContext(Dispatchers.Main){tenantAccountRefresh(t)}
                }
            }.show()
    }
    private fun electricityBill(t:RoomTenant, old:RentalElectricityBill?=null){
        lifecycleScope.launch {
            val existingBills=withContext(Dispatchers.IO){dao.rentalElectricityBills(t.id)}
            val latest=existingBills.maxWithOrNull(compareBy<RentalElectricityBill>{it.billDate}.thenBy{it.id})
            val autoPreviousReading=if(old!=null) old.previousReading else latest?.currentReading ?: 0.0
            val autoPreviousBalance=if(old!=null) old.previousBalance else if(latest==null) 0.0 else {
                val paid=withContext(Dispatchers.IO){dao.rentalElectricityPayments(latest.id).sumOf{it.amount}}
                (latest.amount-paid).coerceAtLeast(0.0)
            }
            val firstBill=latest==null && old==null
            val previousReading=field("Previous meter reading",autoPreviousReading.toString(),true)
            val currentReading=field("Current meter reading",old?.currentReading?.toString() ?: "",true)
            val previousBalance=field("Previous unpaid balance ₹",autoPreviousBalance.toString(),true)
            val oldCurrentCharge=old?.let{(it.amount-it.previousBalance).coerceAtLeast(0.0)}
            val manual=field("Current bill amount (optional; leave blank for units × ₹10)",if(old?.manualAmount==true) oldCurrentCharge?.toString() ?: "" else "",true)
            var billDate=old?.billDate ?: System.currentTimeMillis()
            val dateButton=Button(this@RoomRentalActivity).apply {
                text="Bill date: "+fmt.format(Date(billDate))
                setOnClickListener {
                    val cal=Calendar.getInstance().apply{timeInMillis=billDate}
                    DatePickerDialog(this@RoomRentalActivity,{_,y,m,d->
                        billDate=Calendar.getInstance().apply{set(y,m,d,12,0,0);set(Calendar.MILLISECOND,0)}.timeInMillis
                        text="Bill date: "+fmt.format(Date(billDate))
                    },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            val box=LinearLayout(this@RoomRentalActivity).apply {
                orientation=LinearLayout.VERTICAL;setPadding(12,4,12,4)
                addView(dateButton)
                if(firstBill || old!=null) {
                    addView(previousReading)
                    addView(previousBalance)
                } else {
                    addView(label("Previous meter reading (automatic): $autoPreviousReading",14f))
                    addView(label("Previous unpaid balance (automatic): "+money(autoPreviousBalance),14f))
                }
                addView(currentReading)
                addView(manual)
            }
            AlertDialog.Builder(this@RoomRentalActivity).setTitle(if(old==null) "Electricity bill • ₹10/unit" else "Edit electricity bill • ₹10/unit").setView(ScrollView(this@RoomRentalActivity).apply{addView(box)})
                .setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
                    val prev=if(firstBill || old!=null) previousReading.text.toString().toDoubleOrNull()?:0.0 else autoPreviousReading
                    val curr=currentReading.text.toString().toDoubleOrNull()?:0.0
                    val oldBalance=if(firstBill || old!=null) previousBalance.text.toString().toDoubleOrNull()?:0.0 else autoPreviousBalance
                    val manualAmount=manual.text.toString().toDoubleOrNull()
                    if(currentReading.text.isBlank()||curr<prev||oldBalance<0|| (manualAmount!=null&&manualAmount<0)||
                        ((firstBill || old!=null) && previousReading.text.isBlank())){
                        Toast.makeText(this@RoomRentalActivity,"Enter valid readings and balances",Toast.LENGTH_LONG).show();return@setPositiveButton
                    }
                    val units=curr-prev
                    val currentCharge=manualAmount?:units*10.0
                    val totalAmount=currentCharge+oldBalance
                    lifecycleScope.launch(Dispatchers.IO){
                        val updatedBill=RentalElectricityBill(id=old?.id ?: 0,tenantId=t.id,billDate=billDate,previousReading=prev,currentReading=curr,units=units,previousBalance=oldBalance,amount=totalAmount,manualAmount=manualAmount!=null,note=old?.note ?: "")
                        if(old==null) dao.addRentalElectricityBill(updatedBill) else dao.updateRentalElectricityBill(updatedBill)
                        withContext(Dispatchers.Main){tenantAccountRefresh(t)}
                    }
                }.show()
        }
    }
    private fun electricityPayment(b:RentalElectricityBill){
        val amount=field("Amount received ₹","",true)
        var paymentDate=System.currentTimeMillis()
        val dateButton=Button(this).apply{
            text="Payment date: "+fmt.format(Date(paymentDate))
            setOnClickListener{
                val cal=Calendar.getInstance().apply{timeInMillis=paymentDate}
                DatePickerDialog(this@RoomRentalActivity,{_,y,m,d->
                    paymentDate=Calendar.getInstance().apply{set(y,m,d,12,0,0);set(Calendar.MILLISECOND,0)}.timeInMillis
                    text="Payment date: "+fmt.format(Date(paymentDate))
                },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;addView(dateButton);addView(amount)}
        AlertDialog.Builder(this).setTitle("Electricity payment").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
            val value=amount.text.toString().toDoubleOrNull()?:0.0
            if(value<=0){Toast.makeText(this,"Enter a valid payment amount",Toast.LENGTH_LONG).show();return@setPositiveButton}
            lifecycleScope.launch(Dispatchers.IO){
                dao.addRentalElectricityPayment(RentalElectricityPayment(billId=b.id,paymentDate=paymentDate,amount=value))
                val t=dao.roomTenant(b.tenantId)
                withContext(Dispatchers.Main){if(t!=null)tenantAccountRefresh(t)else showRooms()}
            }
        }.show()
    }
    private fun editElectricityPayment(b:RentalElectricityBill,payment:RentalElectricityPayment){
        val amount=field("Amount received ₹",payment.amount.toString(),true)
        var paymentDate=payment.paymentDate
        val dateButton=Button(this).apply{
            text="Payment date: "+fmt.format(Date(paymentDate))
            setOnClickListener{
                val cal=Calendar.getInstance().apply{timeInMillis=paymentDate}
                DatePickerDialog(this@RoomRentalActivity,{_,y,m,d->
                    paymentDate=Calendar.getInstance().apply{set(y,m,d,12,0,0);set(Calendar.MILLISECOND,0)}.timeInMillis
                    text="Payment date: "+fmt.format(Date(paymentDate))
                },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;addView(dateButton);addView(amount)}
        AlertDialog.Builder(this).setTitle("Edit electricity payment").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Update"){_,_->
            val value=amount.text.toString().toDoubleOrNull()?:0.0
            if(value<=0){Toast.makeText(this,"Enter a valid payment amount",Toast.LENGTH_LONG).show();return@setPositiveButton}
            lifecycleScope.launch(Dispatchers.IO){
                dao.updateRentalElectricityPayment(payment.copy(paymentDate=paymentDate,amount=value))
                val t=dao.roomTenant(b.tenantId)
                withContext(Dispatchers.Main){if(t!=null)tenantAccountRefresh(t)else showRooms()}
            }
        }.show()
    }
    private fun tenantAccountRefresh(t:RoomTenant){lifecycleScope.launch{val room=withContext(Dispatchers.IO){dao.allRentalRooms().firstOrNull{r->dao.tenantsForRoom(r.id).any{it.id==t.id}}};if(room!=null)tenantAccount(room,t)else showRooms()}}
}
