# Flow Android R8 / ProGuard rules

# Keep Room database, DAOs, and entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# Keep domain models serialized/deserialized with Firestore & JSON
-keep class com.flow.todo.domain.model.** { *; }
-keep class com.flow.todo.coach.** { *; }

# Keep WorkManager workers invoked by reflection
-keep class com.flow.todo.coach.work.CoachWorker { *; }

# Keep AppWidgetProvider receivers
-keep class com.flow.todo.widget.** { *; }

# Keep Firebase / Firestore / Play Services
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
}

# Kotlin coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
