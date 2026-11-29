package com.kavvisha.smsexpensetracker.core

/**
 * SMS samples per rule. Account and card digits are anonymised (…9001,
 * …9002, …); the wording follows the bank templates. Add real messages here
 * (with digits masked) whenever a template changes.
 */
const val CARD = "376600*****9001" // Amex BIN, anonymised
const val NTB_ACCT = "1000XXXX9002"
const val SAMPATH_ACCT = "**9003"
const val HNB_ACCT = "0040XXXX9004"

data class Sample(val sender: String, val body: String)

val samples: Map<String, Sample> = mapOf(
    "ntb_card_approved" to Sample(
        "NationsSMS",
        "Transaction Approved on your Card $CARD for LKR 750.00 at SPAR GALLE Available Bal LKR 1380443.96  Call 0114315315 for any inquiry.",
    ),
    "ntb_card_approved_usd" to Sample(
        "NationsSMS",
        "Transaction Approved on your Card $CARD for USD 20.00 at ANTHROPIC SAN FRANCISCO Available Bal LKR 1374443.96  Call 0114315315 for any inquiry.",
    ),
    "ntb_card_approved_multiline" to Sample(
        "Nations SMS",
        "Transaction Approved on your Card $CARD for LKR 1,250.50 at\nUBER EATS\nAvailable Bal LKR 1,373,193.46\nCall 0114315315 for any inquiry.",
    ),
    "ntb_card_reversal" to Sample(
        "NationsSMS",
        "Transaction Reversal Accepted on your Card $CARD for LKR 750.00 at SPAR GALLE Available Bal LKR 1381193.96  Call 0114315315 for any inquiry.",
    ),
    "ntb_debit_pos" to Sample(
        "NationsSMS",
        "A TRANSACTION of LKR 2,450.00 was approved on your A/C No. $NTB_ACCT at KEELLS SUPER NAWALA. Current Bal LKR 85,320.50",
    ),
    "ntb_debit_pos_reversal" to Sample(
        "NationsSMS",
        "A TRANSACTION of LKR 2,450.00 was approved on your A/C No. $NTB_ACCT at POS Reversal Transaction KEELLS SUPER NAWALA. Current Bal LKR 87,770.50",
    ),
    "ntb_account_cefts" to Sample("NationsSMS", "Other Bank Transfer (CEFTS) was performed on your Account No. $NTB_ACCT for LKR 15,000.00 DR"),
    "ntb_account_salary" to Sample("NationsSMS", "Salary was performed on your Account No. $NTB_ACCT for LKR 250,000.00 CR"),
    "ntb_account_loan" to Sample("NationsSMS", "Loan Recovery was performed on your Account No. $NTB_ACCT for LKR 45,000.00 DR"),
    "ntb_account_card_payment" to Sample("NationsSMS", "Nations Cards was performed on your Account No. $NTB_ACCT for LKR 100,000.00 DR"),
    "ntb_account_own_transfer" to Sample("NationsSMS", "Own Account Fund Transfer was performed on your Account No. $NTB_ACCT for LKR 20,000.00 DR"),
    "ntb_account_cash_advance_cr" to Sample("NationsSMS", "Cash advance cr was performed on your Account No. $NTB_ACCT for LKR 50,000.00 CR"),
    "ntb_account_atm_charge_cr" to Sample("NationsSMS", "OTHER BANK ATM CHARG was performed on your Account No. $NTB_ACCT for LKR 100.00 CR"),
    "ntb_account_cefts_reversal" to Sample("NationsSMS", "CEFTS OUTWARD REVERSAL was performed on your Account No. $NTB_ACCT for LKR 15,000.00 CR"),
    "ntb_account_bill" to Sample("NationsSMS", "Bill Payment was performed on your Account No. $NTB_ACCT for LKR 2,500.00 DR"),
    "ntb_account_atm" to Sample("NationsSMS", "ATM Withdrawal was performed on your Account No. $NTB_ACCT for LKR 10,000.00 DR"),
    "ntb_card_payment" to Sample(
        "NationsSMS",
        "Thank you for your payment of LKR 100,000.00 made to Card ending 9001. It will be reflected in your card account shortly.",
    ),
    "ntb_card_cash_advance" to Sample(
        "NationsSMS",
        "Transaction Approved on your Card $CARD for LKR 50,000.00 at Cash advance from MB Available Bal LKR 1,230,000.00  Call 0114315315 for any inquiry.",
    ),
    "ntb_transfer_confirm_funds" to Sample(
        "NationsSMS",
        "Funds successfully transferred! From $NTB_ACCT to 8001XXXX5555 for LKR 15,000.00 Ref 778812",
    ),
    "ntb_transfer_confirm_bill" to Sample(
        "NationsSMS",
        "Your bill Payment made from $NTB_ACCT to DIALOG AXIATA for LKR 2,500.00 was successful.",
    ),
    "sampath_pos" to Sample(
        "SAMPATHTXN",
        "LKR 1,500.00 debited from AC $SAMPATH_ACCT POS/KEELLS SUPER KIRIBATHGODA 27/10/2026 14:30:00 To Inq call 0112303050",
    ),
    "sampath_tfr" to Sample("8822", "LKR 5,000.00 debited from AC $SAMPATH_ACCT TFR Vishwa 27/10/2026 09:10:11 To Inq call 0112303050"),
    "sampath_pos_rev" to Sample("SAMPATHTXN", "LKR 1,500.00 credited to AC $SAMPATH_ACCT POS/REV KEELLS SUPER - For Inq call 0112303050"),
    "sampath_card_payment" to Sample("SAMPATHTXN", "LKR 50,000.00 debited from AC $SAMPATH_ACCT C/Card Payment - For Inq call 0112303050"),
    "hnb_debit" to Sample(
        "HNB",
        "A Transaction for LKR 3,200.00 has been debit ed to Ac No:$HNB_ACCT on 27/10/2026 10:15:20 Remarks :CEB BILL PAYMENT.Bal: LKR 45,210.00",
    ),
    "hnb_generic_own" to Sample(
        "HNB",
        "LKR 10,000.00 debited to Ac No:$HNB_ACCT Reason:Dr. Tran for funding A/c 0040XXXX7777 Bal LKR 35,210.00",
    ),
    "hnb_generic_credit" to Sample("HNB", "LKR 2,000.00 credited to Ac No:$HNB_ACCT Reason:INTEREST Bal LKR 37,210.00"),
    "ignore_otp" to Sample(
        "NationsSMS",
        "Trx Attempted on your Card $CARD at AMAZON. Your One Time Password is 482913. Do not share.",
    ),
    "ignore_declined" to Sample(
        "NationsSMS",
        "Transaction declined on your Card $CARD for LKR 9,000.00 at ABC STORES due to insufficient funds.",
    ),
    "ignore_promo" to Sample("HNB", "Enjoy 20% off at selected restaurants with your HNB Credit Card. T&C apply."),
    "ignore_loyalty" to Sample("SAMPATHTXN", "You have earned 125 points this month. Redeem at any partner outlet."),
    "unrecognised" to Sample("NationsSMS", "Your new card ending 9001 has been dispatched to your registered address."),
)

fun sample(name: String): Sample = samples[name] ?: error("No sample $name")
