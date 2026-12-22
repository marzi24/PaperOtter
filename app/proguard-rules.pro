# Regeln fuer das Verkleinern mit R8 (nur Release-Builds)

# NCNN-Anbindung: Native Methoden und die Klasse, die der C++-Code kennt
-keep class de.papernest.drive.scan.NcnnNet { *; }
-keep class de.papernest.drive.scan.NcnnNet$Tensor { *; }

# Tesseract4Android: Der native Code greift auf Felder und Methoden dieser Klassen zu
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# PdfBox-Android: laedt Schriften und Ressourcen ueber Klassennamen
-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn javax.**

# jcifs-ng (NAS/SMB): laedt Teile ueber Klassennamen; BouncyCastle-Provider findet MD4 (NTLM)
# und RC4 nur ueber Klassennamen, die R8 sonst entfernen wuerde
-keep class jcifs.** { *; }
-dontwarn jcifs.**
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }

# Eigene Klassen behalten (klein, vermeidet Ueberraschungen bei JSON und Reflection)
-keep class de.papernest.drive.** { *; }

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
