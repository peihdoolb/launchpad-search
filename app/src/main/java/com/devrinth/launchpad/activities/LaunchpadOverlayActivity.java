package com.devrinth.launchpad.activities;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Process;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Normalizer;
import java.util.List;

public final class LaunchpadOverlayActivity extends Activity {

    private static final int MAX_RESULTS = 15;
    private static final int ROW_ID_BASE = 0x1000;
    private static final int COLOR_BG_DARK = 0xFF111111;
    private static final int COLOR_BG_ALT = 0xFF181818;
    private static final int COLOR_BG_PRESSED = 0xFF333333;
    private static final int COLOR_INPUT_BG = 0xFF1E1E1E;
    private static final int COLOR_TEXT = 0xFFFFFFFF;
    private static final int COLOR_HINT = 0xFF888888;

    private String[] labels;
    private String[] norms;
    private String[] pkgs;
    private String[] clss;
    private int appCount;
    private boolean ready;
    private boolean launching;
    private volatile boolean destroyed;

    private EditText input;
    private ScrollView scroll;
    private LinearLayout list;

    private final TextView[] rows = new TextView[MAX_RESULTS];
    private final int[] rowAppIdx = new int[MAX_RESULTS];
    private final int[] matchIdx = new int[MAX_RESULTS];
    private final int[] matchScore = new int[MAX_RESULTS];
    private int createdRows;
    private int visibleCount;
    private String pendingQuery = "";

    private int padH;
    private int padV;

    private final View.OnClickListener rowClick = new View.OnClickListener() {
        @Override
        public void onClick(View v) {
            int slot = v.getId() - ROW_ID_BASE;
            if (slot >= 0 && slot < visibleCount) {
                v.setBackgroundColor(COLOR_BG_PRESSED);
                launchApp(rowAppIdx[slot]);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        overridePendingTransition(0, 0);
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        Window w = getWindow();
        if (w != null) {
            w.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            );
        }

        float density = getResources().getDisplayMetrics().density;
        padH = (int) (14f * density);
        padV = (int) (11f * density);
        final int maxScrollH = (int) (getResources().getDisplayMetrics().heightPixels * 0.40f);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeNow();
            }
        });

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(COLOR_BG_DARK);
        card.setClickable(true);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Search app...");
        input.setTextColor(COLOR_TEXT);
        input.setHintTextColor(COLOR_HINT);
        input.setBackgroundColor(COLOR_INPUT_BG);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        input.setPadding(padH, padV, padH, padV);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        card.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        scroll = new ScrollView(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int capped = MeasureSpec.makeMeasureSpec(maxScrollH, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, capped);
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVisibility(View.GONE);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        root.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString();
                if (ready) {
                    filter(q);
                } else {
                    pendingQuery = q;
                }
            }
        });

        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO
                        || actionId == EditorInfo.IME_ACTION_SEARCH
                        || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null
                        && event.getAction() == KeyEvent.ACTION_DOWN
                        && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    if (visibleCount > 0) {
                        launchApp(rowAppIdx[0]);
                    }
                    return true;
                }
                return false;
            }
        });

        input.requestFocus();
        input.post(new Runnable() {
            @Override
            public void run() {
                if (!destroyed) {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }
        });

        indexAppsAsync();
    }

    private void indexAppsAsync() {
        final PackageManager pm = getPackageManager();
        final String selfPkg = getPackageName();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Intent q = new Intent(Intent.ACTION_MAIN);
                q.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(q, 0);
                if (destroyed) {
                    return;
                }

                int total = resolved != null ? resolved.size() : 0;
                String[] tmpLabels = new String[total];
                String[] tmpNorms = new String[total];
                String[] tmpPkgs = new String[total];
                String[] tmpClss = new String[total];
                int n = 0;

                for (int i = 0; i < total; i++) {
                    ResolveInfo ri = resolved.get(i);
                    ActivityInfo ai = ri.activityInfo;
                    if (ai == null || ai.packageName == null || ai.name == null) {
                        continue;
                    }
                    if (selfPkg.equals(ai.packageName)) {
                        continue;
                    }
                    CharSequence cs = ri.loadLabel(pm);
                    String label = cs != null ? cs.toString().trim() : ai.packageName;
                    if (label.isEmpty()) {
                        label = ai.packageName;
                    }
                    tmpLabels[n] = label;
                    tmpNorms[n] = fold(label);
                    tmpPkgs[n] = ai.packageName;
                    tmpClss[n] = ai.name;
                    n++;
                }

                shellSort(tmpLabels, tmpNorms, tmpPkgs, tmpClss, n);

                final String[] fLabels = tmpLabels;
                final String[] fNorms = tmpNorms;
                final String[] fPkgs = tmpPkgs;
                final String[] fClss = tmpClss;
                final int fCount = n;

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) {
                            return;
                        }
                        labels = fLabels;
                        norms = fNorms;
                        pkgs = fPkgs;
                        clss = fClss;
                        appCount = fCount;
                        ready = true;
                        if (pendingQuery != null && !pendingQuery.isEmpty()) {
                            String pq = pendingQuery;
                            pendingQuery = "";
                            filter(pq);
                        }
                    }
                });
            }
        }).start();
    }

    private void filter(String raw) {
        String q = fold(raw).trim();
        if (q.isEmpty()) {
            visibleCount = 0;
            scroll.setVisibility(View.GONE);
            return;
        }

        int count = 0;
        int n = appCount;
        String[] ns = norms;
        String[] ps = pkgs;
        int[] mIdx = matchIdx;
        int[] mScore = matchScore;

        for (int i = 0; i < n; i++) {
            int score = computeScore(q, ns[i], ps[i]);
            if (score < 0) {
                continue;
            }
            if (count < MAX_RESULTS) {
                int pos = count;
                while (pos > 0 && score < mScore[pos - 1]) {
                    mScore[pos] = mScore[pos - 1];
                    mIdx[pos] = mIdx[pos - 1];
                    pos--;
                }
                mScore[pos] = score;
                mIdx[pos] = i;
                count++;
            } else if (score < mScore[MAX_RESULTS - 1]) {
                int pos = MAX_RESULTS - 1;
                while (pos > 0 && score < mScore[pos - 1]) {
                    mScore[pos] = mScore[pos - 1];
                    mIdx[pos] = mIdx[pos - 1];
                    pos--;
                }
                mScore[pos] = score;
                mIdx[pos] = i;
            }
        }

        visibleCount = count;
        if (count == 0) {
            scroll.setVisibility(View.GONE);
            return;
        }

        for (int i = 0; i < count; i++) {
            TextView tv = rows[i];
            if (tv == null) {
                tv = new TextView(this);
                tv.setId(ROW_ID_BASE + i);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                tv.setPadding(padH, padV, padH, padV);
                tv.setOnClickListener(rowClick);
                rows[i] = tv;
                list.addView(tv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                ));
                createdRows++;
            }
            int idx = mIdx[i];
            rowAppIdx[i] = idx;
            tv.setBackgroundColor((i & 1) == 0 ? COLOR_BG_DARK : COLOR_BG_ALT);
            tv.setText(labels[idx]);
            if (tv.getVisibility() != View.VISIBLE) {
                tv.setVisibility(View.VISIBLE);
            }
        }

        for (int i = count; i < createdRows; i++) {
            if (rows[i].getVisibility() != View.GONE) {
                rows[i].setVisibility(View.GONE);
            }
        }

        if (scroll.getVisibility() != View.VISIBLE) {
            scroll.setVisibility(View.VISIBLE);
        }
        scroll.scrollTo(0, 0);
    }

    private static int computeScore(String q, String norm, String pkg) {
        if (norm.startsWith(q)) {
            int len = norm.length();
            return len < 999 ? len : 999;
        }
        if (hasWordBoundaryMatch(q, norm)) {
            int len = norm.length();
            return 1000 + (len < 999 ? len : 999);
        }
        int subPos = norm.indexOf(q);
        if (subPos >= 0) {
            int bonus = subPos < 999 ? subPos : 999;
            return 2000 + bonus;
        }
        int fuzzyGap = fuzzyGapScore(q, norm);
        if (fuzzyGap >= 0) {
            return 3000 + (fuzzyGap < 999 ? fuzzyGap : 999);
        }
        int pkgPos = indexOfIgnoreCaseAscii(pkg, q);
        if (pkgPos >= 0) {
            return 4000 + (pkgPos < 999 ? pkgPos : 999);
        }
        return -1;
    }

    private static boolean hasWordBoundaryMatch(String q, String target) {
        int qLen = q.length();
        int tLen = target.length();
        if (qLen > tLen) {
            return false;
        }
        for (int i = 1; i <= tLen - qLen; i++) {
            char prev = target.charAt(i - 1);
            if (prev == ' ' || prev == '-' || prev == '_' || prev == '.' || prev == '/') {
                if (target.regionMatches(i, q, 0, qLen)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int fuzzyGapScore(String q, String target) {
        int qLen = q.length();
        int tLen = target.length();
        if (qLen > tLen) {
            return -1;
        }
        int qi = 0;
        int first = -1;
        int last = 0;
        for (int ti = 0; ti < tLen; ti++) {
            if (target.charAt(ti) == q.charAt(qi)) {
                if (first < 0) {
                    first = ti;
                }
                last = ti;
                qi++;
                if (qi == qLen) {
                    return (last - first - qLen + 1) + first;
                }
            }
        }
        return -1;
    }

    private static int indexOfIgnoreCaseAscii(String haystack, String needleLower) {
        int hLen = haystack.length();
        int nLen = needleLower.length();
        if (nLen == 0) {
            return 0;
        }
        if (nLen > hLen) {
            return -1;
        }
        char first = needleLower.charAt(0);
        int max = hLen - nLen;
        for (int i = 0; i <= max; i++) {
            char c = haystack.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32);
            }
            if (c != first) {
                continue;
            }
            int j = 1;
            while (j < nLen) {
                char hc = haystack.charAt(i + j);
                if (hc >= 'A' && hc <= 'Z') {
                    hc = (char) (hc + 32);
                }
                if (hc != needleLower.charAt(j)) {
                    break;
                }
                j++;
            }
            if (j == nLen) {
                return i;
            }
        }
        return -1;
    }

    private static String fold(String s) {
        if (s == null) {
            return "";
        }
        int len = s.length();
        boolean nonAscii = false;
        boolean upper = false;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 128) {
                nonAscii = true;
                break;
            }
            if (c >= 'A' && c <= 'Z') {
                upper = true;
            }
        }
        if (!nonAscii) {
            if (!upper) {
                return s;
            }
            char[] buf = new char[len];
            for (int i = 0; i < len; i++) {
                char c = s.charAt(i);
                buf[i] = (c >= 'A' && c <= 'Z') ? (char) (c + 32) : c;
            }
            return new String(buf);
        }

        String norm = Normalizer.normalize(s, Normalizer.Form.NFD);
        int nLen = norm.length();
        StringBuilder sb = new StringBuilder(nLen);
        for (int i = 0; i < nLen; i++) {
            char c = norm.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            if (c == '\u0111' || c == '\u0110') {
                sb.append('d');
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static void shellSort(String[] labels, String[] norms, String[] pkgs, String[] clss, int n) {
        for (int gap = n >>> 1; gap > 0; gap >>>= 1) {
            for (int i = gap; i < n; i++) {
                String tl = labels[i];
                String tn = norms[i];
                String tp = pkgs[i];
                String tc = clss[i];
                int j = i;
                while (j >= gap && tn.compareTo(norms[j - gap]) < 0) {
                    labels[j] = labels[j - gap];
                    norms[j] = norms[j - gap];
                    pkgs[j] = pkgs[j - gap];
                    clss[j] = clss[j - gap];
                    j -= gap;
                }
                labels[j] = tl;
                norms[j] = tn;
                pkgs[j] = tp;
                clss[j] = tc;
            }
        }
    }

    private void launchApp(int idx) {
        if (launching || idx < 0 || idx >= appCount) {
            return;
        }
        launching = true;

        hideKeyboard();

        String pkg = pkgs[idx];
        String cls = clss[idx];
        Throwable err = null;
        boolean started = false;

        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(new ComponentName(pkg, cls));
            } else if (cls != null && intent.getComponent() != null && !cls.equals(intent.getComponent().getClassName())) {
                intent.setComponent(new ComponentName(pkg, cls));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(intent);
            started = true;
        } catch (Throwable t) {
            err = t;
        }

        if (!started) {
            try {
                LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
                if (la != null) {
                    la.startMainActivity(new ComponentName(pkg, cls), Process.myUserHandle(), null, null);
                    started = true;
                }
            } catch (Throwable t) {
                if (err == null) {
                    err = t;
                }
            }
        }

        if (!started) {
            launching = false;
            String msg = err != null ? err.getClass().getSimpleName() : "unknown";
            Toast.makeText(this, "Cannot open: " + msg, Toast.LENGTH_SHORT).show();
            return;
        }

        if (input != null) {
            input.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !destroyed) {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                }
            }, 500);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && input != null) {
            imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        }
    }

    private void closeNow() {
        if (!isFinishing()) {
            hideKeyboard();
            finish();
            overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        closeNow();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
        if (isFinishing()) {
            System.exit(0);
        }
    }
}
