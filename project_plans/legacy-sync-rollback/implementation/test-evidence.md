# Test evidence (2026-12-19, HEAD 9ab3abe11)

Reviewer note: a worktree has no local.properties, so Bazel analysis fails with a missing aapt2 target unless `export ANDROID_HOME=$HOME/Android/Sdk` is set first.

```
ANDROID_HOME=$HOME/Android/Sdk bazel test //kmp:business_tests --test_output=errors
//kmp/modules:ai_business_tests                                 (cached) PASSED in 3.7s
//kmp/modules:asset_business_tests                              (cached) PASSED in 3.9s
//kmp/modules:console_business_tests                            (cached) PASSED in 11.3s
//kmp/modules:core_business_tests                               (cached) PASSED in 0.8s
//kmp/modules:devices_business_tests                            (cached) PASSED in 2.1s
//kmp/modules:git_business_tests                                (cached) PASSED in 37.8s
//kmp/modules:merge_business_tests                              (cached) PASSED in 1.4s
//kmp/modules:model_business_tests                              (cached) PASSED in 1.0s
//kmp/modules:persist_business_tests                            (cached) PASSED in 4.3s
//kmp/modules:platform_business_tests                           (cached) PASSED in 0.6s
//kmp/modules:sketch_core_business_tests                        (cached) PASSED in 4.7s
//kmp/modules:sketch_runtime_business_tests                     (cached) PASSED in 28.1s
//kmp/modules:transfer_business_tests                           (cached) PASSED in 1.5s
//kmp/modules:ui_app_business_tests                             (cached) PASSED in 12.9s
//kmp/modules:ui_found_business_tests                           (cached) PASSED in 0.7s
//kmp/modules:ui_main_business_tests                            (cached) PASSED in 9.4s
//kmp/modules:ui_sketch_business_tests                          (cached) PASSED in 16.0s
//kmp/src/businessTest/kotlin:business_tests                    (cached) PASSED in 41.5s
Executed 0 out of 18 tests: 18 tests pass.
```

Named cases in bazel-testlogs/kmp/src/businessTest/kotlin/business_tests/test.xml (0 failure/error elements of 4013 testcases):
```
testcase name='read_should_leaveLegacyKeysUnchanged_When_MigrationRuns' classname='dev.stapler.stelekit.jobs.schedule.TaskSettingsStoreMigrationTest'
testcase name='setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled' classname='dev.stapler.stelekit.git.GitSyncScheduleControllerTest'
```
