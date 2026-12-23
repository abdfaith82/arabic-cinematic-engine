// محرك الوثائقي — JNI bridge to llama.cpp for on-device GGUF inference.
// Grammar-constrained plan output (schema GBNF, native/plan-grammar.gbnf), ctx 4096,
// threads capped, cancellable, progress = tokens generated so far.
// v1.2: optional LoRA adapter (قطعة تدريب) loaded over the base model via
// llama_adapter_lora_init + llama_set_adapters_lora (pinned llama.cpp,
// see CMakeLists.txt). Empty adapter path = base model alone, as before.
// Any failure returns "ERROR:<arabic reason>" — never fakes output.
#include <jni.h>
#include <atomic>
#include <cstring>
#include <string>
#include <vector>
#include "llama.h"

static std::atomic<bool> g_cancel{false};
static std::atomic<int> g_progress{0};

static const char *JSON_GRAMMAR = R"GBNF(
root ::= story
ws ::= [ 	
]*
story ::= "{" ws "\"title\":" str "," ws "\"opening\":" str "," ws "\"ending\":" str "," ws "\"credits\":" str "," ws "\"characters\":[" strlist "]" "," ws "\"scenes\":[" scenelist "]" ws "}"
strlist ::= str ("," str)*
scenelist ::= scene ("," scene)*
scene ::= "{" ws "\"title\":" str "," ws "\"place\":" str "," ws "\"durationSec\":" num "," ws "\"camera\":" camera "," ws "\"weather\":" weather "," ws "\"caption\":" str "," ws "\"effects\":[" strlist "]" "," ws "\"lines\":[" linelist "]" ws "}"
linelist ::= line ("," line)*
line ::= "{" ws "\"speaker\":" str "," ws "\"text\":" str "," ws "\"action\":" action "," ws "\"expression\":" expr "," ws "\"voicePitch\":" num ws "}"
str ::= "\"" ([^"\] | "\" ["\/bfnrt])* "\""
num ::= [0-9]+ ("." [0-9]+)?
camera ::= "\"WIDE\"" | "\"CLOSE\"" | "\"FACE\"" | "\"MOVE\"" | "\"PAN\""
weather ::= "\"NONE\"" | "\"RAIN\"" | "\"SNOW\"" | "\"WIND\"" | "\"LIGHTNING\""
action ::= "\"WAVE\"" | "\"TALK\"" | "\"WALK\"" | "\"JOG\"" | "\"DANCE\"" | "\"BOW\"" | "\"LAUGH\"" | "\"THINK\"" | "\"POINT\"" | "\"CARRY\"" | "\"SIT\"" | "\"IDLE\"" | "\"WINK\""
expr ::= "\"NEUTRAL\"" | "\"HAPPY\"" | "\"SAD\"" | "\"SURPRISED\"" | "\"ANGRY\""
)GBNF";

static std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return "";
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_abd_cinematicengine_StoryLlmNative_generate(JNIEnv *env, jobject, jstring jpath,
                                      jstring jadapter, jfloat jscale,
                                      jstring jsystem, jstring juser,
                                      jint maxTokens, jstring jtemplate) {
    g_cancel = false;
    g_progress = 0;
    std::string path = jstr(env, jpath);
    std::string adapterPath = jstr(env, jadapter);
    float adapterScale = jscale;
    if (adapterScale < 0.0f) adapterScale = 0.0f;
    if (adapterScale > 1.5f) adapterScale = 1.5f;
    std::string system = jstr(env, jsystem);
    std::string user = jstr(env, juser);
    std::string tmplChoice = jstr(env, jtemplate);
    auto fail = [&](const std::string &m) {
        return env->NewStringUTF(("ERROR:" + m).c_str());
    };

    llama_backend_init();
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0; // CPU only — honest on mid-range phones
    llama_model *model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) return fail("تعذّر تحميل ملف النموذج — يمكن الملف ناقص أو معماريته مش مدعومة بهالإصدار");
    const llama_vocab *vocab = llama_model_get_vocab(model);

    // LoRA adapter (v1.2): load over the base model BEFORE creating the
    // context, apply with the requested scale, free after the context and
    // before the model (llama.cpp lifetime order).
    llama_adapter_lora *adapter = nullptr;
    if (!adapterPath.empty()) {
        adapter = llama_adapter_lora_init(model, adapterPath.c_str());
        if (!adapter) {
            llama_model_free(model);
            return fail("تعذّر تركيب قطعة التدريب على هالنموذج الأساسي — يمكن القطعة معمولة لنموذج تاني (معمارية مختلفة) أو ملفها ناقص. جرّب النموذج الأساسي لحالو أو اربط القطعة بالنموذج اللي تدرّبت عليه");
        }
    }
    auto cleanup = [&](llama_context *c, llama_sampler *sm) {
        if (sm) llama_sampler_free(sm);
        if (c) llama_free(c);
        if (adapter) llama_adapter_lora_free(adapter);
        llama_model_free(model);
    };

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = 6144;
    cparams.n_threads = 4;
    cparams.n_threads_batch = 4;
    llama_context *ctx = llama_init_from_model(model, cparams);
    if (!ctx) { cleanup(nullptr, nullptr); return fail("تعذّر تجهيز سياق النموذج — يمكن الرام مش كافية"); }
    if (adapter) {
        llama_adapter_lora *adapters[1] = {adapter};
        float scales[1] = {adapterScale};
        if (llama_set_adapters_lora(ctx, adapters, 1, scales) != 0) {
            cleanup(ctx, nullptr);
            return fail("تعذّر تفعيل قطعة التدريب على هالنموذج — يمكنها مش مطابقة إلو. فكّ ربطها أو اربطها بالنموذج الصح");
        }
    }

    // Chat template: Abd's per-model choice (v1.1 imported models);
    // "auto" = template embedded in the GGUF, ChatML fallback.
    std::string prompt;
    if (tmplChoice == "chatml") {
        prompt = "<|im_start|>system\n" + system + "<|im_end|>\n<|im_start|>user\n" +
                 user + "<|im_end|>\n<|im_start|>assistant\n";
    } else if (tmplChoice == "llama3") {
        prompt = "<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n" + system +
                 "<|eot_id|><|start_header_id|>user<|end_header_id|>\n\n" + user +
                 "<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n";
    } else if (tmplChoice == "gemma") {
        prompt = "<start_of_turn>user\n" + system + "\n\n" + user +
                 "<end_of_turn>\n<start_of_turn>model\n";
    } else if (tmplChoice == "plain") {
        prompt = system + "\n\n" + user + "\n\n";
    }
    const char *tmpl = prompt.empty() ? llama_model_chat_template(model, nullptr) : nullptr;
    llama_chat_message msgs[2] = {{"system", system.c_str()}, {"user", user.c_str()}};
    if (tmpl) {
        int32_t need = llama_chat_apply_template(tmpl, msgs, 2, true, nullptr, 0);
        if (need > 0) {
            std::vector<char> buf(need + 1);
            int32_t got = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t)buf.size());
            if (got > 0) prompt.assign(buf.data(), got);
        }
    }
    if (prompt.empty()) {
        prompt = "<|im_start|>system\n" + system + "<|im_end|>\n<|im_start|>user\n" +
                 user + "<|im_end|>\n<|im_start|>assistant\n";
    }

    int n_prompt = -llama_tokenize(vocab, prompt.c_str(), (int32_t)prompt.size(),
                                   nullptr, 0, true, true);
    if (n_prompt <= 0) { cleanup(ctx, nullptr); return fail("تعذّر ترميز الطلب"); }
    std::vector<llama_token> tokens(n_prompt);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t)prompt.size(),
                       tokens.data(), n_prompt, true, true) < 0) {
        cleanup(ctx, nullptr); return fail("تعذّر ترميز الطلب");
    }
    if (n_prompt > 4200) { cleanup(ctx, nullptr); return fail("الوصف طويل كتير على النموذج المحلي — قصّره شوي"); }

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_grammar(vocab, JSON_GRAMMAR, "root"));
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    llama_batch batch = llama_batch_get_one(tokens.data(), n_prompt);
    std::string out;
    std::string err;
    if (llama_decode(ctx, batch) != 0) err = "تعذّر بدء التوليد";
    int limit = maxTokens > 0 ? maxTokens : 700;
    for (int i = 0; err.empty() && i < limit; i++) {
        if (g_cancel) { err = "ألغيت التوليد"; break; }
        llama_token tok = llama_sampler_sample(smpl, ctx, -1);
        llama_sampler_accept(smpl, tok);
        if (llama_vocab_is_eog(vocab, tok)) break;
        char piece[256];
        int n = llama_token_to_piece(vocab, tok, piece, sizeof(piece), 0, true);
        if (n > 0) out.append(piece, n);
        g_progress = i + 1;
        llama_batch one = llama_batch_get_one(&tok, 1);
        if (llama_decode(ctx, one) != 0) { err = "توقّف التوليد بنصّه"; break; }
        // grammar guarantees balanced JSON; stop once root object closes
        if (!out.empty() && out.back() == '}') {
            int depth = 0; bool inStr = false, esc = false;
            for (char c : out) {
                if (esc) { esc = false; continue; }
                if (c == '\\' && inStr) { esc = true; continue; }
                if (c == '"') inStr = !inStr;
                else if (!inStr && c == '{') depth++;
                else if (!inStr && c == '}') depth--;
            }
            if (depth == 0) break;
        }
    }
    cleanup(ctx, smpl);
    if (!err.empty() && out.empty()) return fail(err);
    if (out.empty()) return fail("النموذج ما طلّع نتيجة — جرّب وصف أوضح أو النموذج التاني");
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_abd_cinematicengine_StoryLlmNative_cancel(JNIEnv *, jobject) { g_cancel = true; }

extern "C" JNIEXPORT jint JNICALL
Java_com_abd_cinematicengine_StoryLlmNative_progress(JNIEnv *, jobject) { return g_progress.load(); }
