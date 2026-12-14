# Reglas de R8 propias de FirstLast.
#
# Firebase, Play Services (anuncios), Compose, WorkManager, Coil y las corrutinas traen
# sus propias reglas dentro de cada biblioteca: no hace falta (y es contraproducente)
# conservarlas enteras aquí. La app lee Firestore campo por campo (getString, getLong…),
# sin reflexión, así que los modelos tampoco necesitan reglas.

# Informes de fallos con archivo y número de línea (Play Console usa mapping.txt)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager guarda el nombre de la clase del worker en su base de datos: si cambiara
# entre versiones, los avisos ya programados fallarían al actualizar la app.
-keep class com.appgrouplab.firstlast.data.MatchNotificationWorker { *; }

# Clases opcionales que referencian algunas dependencias y que la app no usa
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
