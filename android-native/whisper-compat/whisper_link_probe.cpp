#include "whisper.h"

int main() {
    const whisper_context_params params = whisper_context_default_params();
    (void) params;
    return whisper_lang_id("en") < 0 ? 1 : 0;
}
