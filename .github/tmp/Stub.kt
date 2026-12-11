package shim.foundationmodels
import platform.darwin.NSObject
class FoundationModelsShim : NSObject() {
    fun checkAvailabilityWithCompletion(completion: (Long, String?) -> Unit) {}
    fun formatWithTranscript(transcript: String, systemPrompt: String, completion: (String?, Long, String?) -> Unit) {}
}
