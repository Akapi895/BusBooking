# Implementation files — V30 / Admin Console

> **Tài liệu lịch sử.** Danh sách file của nhánh `vyndm/dev` trước khi gộp `dev`; nhiều đường dẫn đã đổi hoặc bị xoá sau khi tách module.

Git working tree so với HEAD `c5f5022`, branch `vyndm/dev`; không stage/commit/push. Renames hiện được Git biểu diễn bằng deleted old path + added new path.

Added: 28; Deleted: 16; Modified: 94. Hai Modified files được ghi rõ là pre-existing-only, không quy cho implementation mới.

| Status | File | Note |
|---|---|---|
| Modified | [.env.docker.example](../../.env.docker.example) |  |
| Modified | [.env.example](../../.env.example) |  |
| Modified | [.github/workflows/ci.yml](../../.github/workflows/ci.yml) |  |
| Modified | [README.md](../../README.md) |  |
| Modified | [compose.yaml](../../compose.yaml) |  |
| Modified | [deploy/nginx/nginx-app.conf](../../deploy/nginx/nginx-app.conf) |  |
| Modified | [docs-improvement/01-overview-and-requirements.md](../../docs-improvement/01-overview-and-requirements.md) |  |
| Modified | [docs-improvement/02-database-design.md](../../docs-improvement/02-database-design.md) |  |
| Modified | [docs-improvement/03-system-architecture.md](../../docs-improvement/03-system-architecture.md) |  |
| Modified | [docs-improvement/04-api-design.md](../../docs-improvement/04-api-design.md) |  |
| Modified | [docs-improvement/05-source-code-design.md](../../docs-improvement/05-source-code-design.md) |  |
| Modified | [docs-improvement/06-running-guide.md](../../docs-improvement/06-running-guide.md) |  |
| Modified | [docs-improvement/openapi.json](../../docs-improvement/openapi.json) |  |
| Modified | [docs-improvement/phase-2/README.md](../../docs-improvement/phase-2/README.md) |  |
| Added | [docs-improvement/phase-2/admin-console-verification.md](../../docs-improvement/phase-2/admin-console-verification.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/README.md](../../docs-improvement/phase-2/diagrams/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/deployment/README.md](../../docs-improvement/phase-2/diagrams/deployment/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/deployment/deployment.mmd](../../docs-improvement/phase-2/diagrams/deployment/deployment.mmd) |  |
| Modified | [docs-improvement/phase-2/diagrams/deployment/deployment.puml](../../docs-improvement/phase-2/diagrams/deployment/deployment.puml) |  |
| Modified | [docs-improvement/phase-2/diagrams/erd/README.md](../../docs-improvement/phase-2/diagrams/erd/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/erd/database.dbml](../../docs-improvement/phase-2/diagrams/erd/database.dbml) |  |
| Modified | [docs-improvement/phase-2/diagrams/sequence/README.md](../../docs-improvement/phase-2/diagrams/sequence/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/sequence/api-sequence.mmd](../../docs-improvement/phase-2/diagrams/sequence/api-sequence.mmd) |  |
| Modified | [docs-improvement/phase-2/diagrams/sequence/api-sequence.puml](../../docs-improvement/phase-2/diagrams/sequence/api-sequence.puml) |  |
| Added | [docs-improvement/phase-2/diagrams/sequence/auth-sequence.mmd](../../docs-improvement/phase-2/diagrams/sequence/auth-sequence.mmd) |  |
| Added | [docs-improvement/phase-2/diagrams/sequence/auth-sequence.puml](../../docs-improvement/phase-2/diagrams/sequence/auth-sequence.puml) |  |
| Modified | [docs-improvement/phase-2/diagrams/system-architecture/README.md](../../docs-improvement/phase-2/diagrams/system-architecture/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/system-architecture/system-architecture.mmd](../../docs-improvement/phase-2/diagrams/system-architecture/system-architecture.mmd) |  |
| Modified | [docs-improvement/phase-2/diagrams/system-architecture/system-architecture.puml](../../docs-improvement/phase-2/diagrams/system-architecture/system-architecture.puml) |  |
| Modified | [docs-improvement/phase-2/diagrams/use-case/README.md](../../docs-improvement/phase-2/diagrams/use-case/README.md) |  |
| Modified | [docs-improvement/phase-2/diagrams/use-case/use-case.mmd](../../docs-improvement/phase-2/diagrams/use-case/use-case.mmd) |  |
| Modified | [docs-improvement/phase-2/diagrams/use-case/use-case.puml](../../docs-improvement/phase-2/diagrams/use-case/use-case.puml) |  |
| Added | [docs-improvement/phase-2/implementation-files.md](../../docs-improvement/phase-2/implementation-files.md) |  |
| Modified | [docs-improvement/phase-2/standards-compliance.md](../../docs-improvement/phase-2/standards-compliance.md) |  |
| Modified | [docs-improvement/phase-2/verification-report.md](../../docs-improvement/phase-2/verification-report.md) |  |
| Modified | [docs-improvement/phase-2/what-changed.md](../../docs-improvement/phase-2/what-changed.md) |  |
| Modified | [frontend/README.md](../../frontend/README.md) |  |
| Added | [frontend/admin.browser.test.cjs](../../frontend/admin.browser.test.cjs) |  |
| Added | [frontend/admin.html](../../frontend/admin.html) |  |
| Added | [frontend/admin/admin.css](../../frontend/admin/admin.css) |  |
| Added | [frontend/admin/admin.js](../../frontend/admin/admin.js) |  |
| Added | [frontend/admin/resources.js](../../frontend/admin/resources.js) |  |
| Modified | [frontend/app.js](../../frontend/app.js) |  |
| Modified | [frontend/app.test.cjs](../../frontend/app.test.cjs) |  |
| Modified | [frontend/browser.test.cjs](../../frontend/browser.test.cjs) | Pre-existing edit retained; implementation integrated |
| Modified | [frontend/index.html](../../frontend/index.html) | Pre-existing edit retained; implementation integrated |
| Added | [frontend/local.e2e.cjs](../../frontend/local.e2e.cjs) |  |
| Added | [frontend/shared/api.js](../../frontend/shared/api.js) |  |
| Added | [frontend/shared/ui.js](../../frontend/shared/ui.js) |  |
| Modified | [frontend/style.css](../../frontend/style.css) | Pre-existing edit only; preserved byte-for-byte |
| Modified | [load-tests/ACCEPTANCE.md](../../load-tests/ACCEPTANCE.md) |  |
| Modified | [load-tests/README.md](../../load-tests/README.md) |  |
| Modified | [load-tests/scripts/bbtest/acceptance.py](../../load-tests/scripts/bbtest/acceptance.py) |  |
| Modified | [load-tests/scripts/bbtest/contracts.py](../../load-tests/scripts/bbtest/contracts.py) |  |
| Modified | [load-tests/scripts/bbtest/fixtures.py](../../load-tests/scripts/bbtest/fixtures.py) |  |
| Modified | [load-tests/scripts/bbtest/report.py](../../load-tests/scripts/bbtest/report.py) |  |
| Modified | [load-tests/scripts/bbtest/runtime.py](../../load-tests/scripts/bbtest/runtime.py) |  |
| Modified | [load-tests/scripts/run_hotspot_scaling.py](../../load-tests/scripts/run_hotspot_scaling.py) |  |
| Modified | [load-tests/scripts/run_soak.py](../../load-tests/scripts/run_soak.py) |  |
| Modified | [load-tests/tests/test_harness.py](../../load-tests/tests/test_harness.py) |  |
| Modified | [load-tests/tests/test_smoke.py](../../load-tests/tests/test_smoke.py) |  |
| Added | [postman/README.md](../../postman/README.md) |  |
| Added | [postman/collections/admin-console/.resources/definition.yaml](../../postman/collections/admin-console/.resources/definition.yaml) |  |
| Added | [postman/collections/admin-console/admin-bookings.request.yaml](../../postman/collections/admin-console/admin-bookings.request.yaml) |  |
| Added | [postman/collections/admin-console/admin-totp-status.request.yaml](../../postman/collections/admin-console/admin-totp-status.request.yaml) |  |
| Added | [postman/collections/admin-console/guest-admin-denied.request.yaml](../../postman/collections/admin-console/guest-admin-denied.request.yaml) |  |
| Added | [postman/collections/admin-console/role-assignment-denied.request.yaml](../../postman/collections/admin-console/role-assignment-denied.request.yaml) |  |
| Added | [postman/collections/admin-console/user-admin-denied.request.yaml](../../postman/collections/admin-console/user-admin-denied.request.yaml) |  |
| Modified | [render.yaml](../../render.yaml) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminBookingController.java](../../src/main/java/com/example/busbooking/api/controller/AdminBookingController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminLocationController.java](../../src/main/java/com/example/busbooking/api/controller/AdminLocationController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminOperatorController.java](../../src/main/java/com/example/busbooking/api/controller/AdminOperatorController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminRouteController.java](../../src/main/java/com/example/busbooking/api/controller/AdminRouteController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminTripController.java](../../src/main/java/com/example/busbooking/api/controller/AdminTripController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AdminVehicleController.java](../../src/main/java/com/example/busbooking/api/controller/AdminVehicleController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/AuthController.java](../../src/main/java/com/example/busbooking/api/controller/AuthController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/BookingController.java](../../src/main/java/com/example/busbooking/api/controller/BookingController.java) |  |
| Deleted | `src/main/java/com/example/busbooking/api/controller/RoleManagementController.java` |  |
| Modified | [src/main/java/com/example/busbooking/api/controller/UserController.java](../../src/main/java/com/example/busbooking/api/controller/UserController.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/LoginRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/LoginRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/RegisterRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/RegisterRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/ResendVerificationRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/ResendVerificationRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/ResetPasswordRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/ResetPasswordRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/TotpDisableRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/TotpDisableRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/auth/VerifyEmailRequest.java](../../src/main/java/com/example/busbooking/api/dto/auth/VerifyEmailRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/user/ChangePasswordRequest.java](../../src/main/java/com/example/busbooking/api/dto/user/ChangePasswordRequest.java) |  |
| Deleted | `src/main/java/com/example/busbooking/api/dto/user/ChangeRoleRequest.java` |  |
| Modified | [src/main/java/com/example/busbooking/api/dto/user/UpdateProfileRequest.java](../../src/main/java/com/example/busbooking/api/dto/user/UpdateProfileRequest.java) |  |
| Modified | [src/main/java/com/example/busbooking/business/port/repository/BookingRepository.java](../../src/main/java/com/example/busbooking/business/port/repository/BookingRepository.java) |  |
| Deleted | `src/main/java/com/example/busbooking/business/port/repository/RoleManagementRepository.java` |  |
| Modified | [src/main/java/com/example/busbooking/business/port/repository/TotpRepository.java](../../src/main/java/com/example/busbooking/business/port/repository/TotpRepository.java) |  |
| Modified | [src/main/java/com/example/busbooking/business/port/repository/UserRepository.java](../../src/main/java/com/example/busbooking/business/port/repository/UserRepository.java) |  |
| Modified | [src/main/java/com/example/busbooking/business/service/BookingService.java](../../src/main/java/com/example/busbooking/business/service/BookingService.java) |  |
| Added | [src/main/java/com/example/busbooking/business/service/BootstrapAdminService.java](../../src/main/java/com/example/busbooking/business/service/BootstrapAdminService.java) |  |
| Deleted | `src/main/java/com/example/busbooking/business/service/BootstrapSuperAdminService.java` |  |
| Deleted | `src/main/java/com/example/busbooking/business/service/RoleManagementService.java` |  |
| Modified | [src/main/java/com/example/busbooking/business/service/TotpService.java](../../src/main/java/com/example/busbooking/business/service/TotpService.java) |  |
| Added | [src/main/java/com/example/busbooking/config/BootstrapAdminProperties.java](../../src/main/java/com/example/busbooking/config/BootstrapAdminProperties.java) |  |
| Deleted | `src/main/java/com/example/busbooking/config/BootstrapSuperAdminProperties.java` |  |
| Modified | [src/main/java/com/example/busbooking/config/OpenApiConfig.java](../../src/main/java/com/example/busbooking/config/OpenApiConfig.java) |  |
| Modified | [src/main/java/com/example/busbooking/config/UserConfig.java](../../src/main/java/com/example/busbooking/config/UserConfig.java) |  |
| Modified | [src/main/java/com/example/busbooking/data/adapter/BookingRepositoryAdapter.java](../../src/main/java/com/example/busbooking/data/adapter/BookingRepositoryAdapter.java) |  |
| Deleted | `src/main/java/com/example/busbooking/data/adapter/RoleManagementRepositoryAdapter.java` |  |
| Modified | [src/main/java/com/example/busbooking/data/adapter/TotpRepositoryAdapter.java](../../src/main/java/com/example/busbooking/data/adapter/TotpRepositoryAdapter.java) |  |
| Modified | [src/main/java/com/example/busbooking/data/adapter/UserRepositoryAdapter.java](../../src/main/java/com/example/busbooking/data/adapter/UserRepositoryAdapter.java) |  |
| Modified | [src/main/java/com/example/busbooking/data/repository/SpringDataBookingRepository.java](../../src/main/java/com/example/busbooking/data/repository/SpringDataBookingRepository.java) |  |
| Modified | [src/main/java/com/example/busbooking/data/repository/SpringDataUserRepository.java](../../src/main/java/com/example/busbooking/data/repository/SpringDataUserRepository.java) |  |
| Modified | [src/main/java/com/example/busbooking/domain/enums/RoleName.java](../../src/main/java/com/example/busbooking/domain/enums/RoleName.java) |  |
| Deleted | `src/main/java/com/example/busbooking/domain/exception/AccountNotEligibleException.java` |  |
| Deleted | `src/main/java/com/example/busbooking/domain/exception/SuperAdminAlreadyExistsException.java` |  |
| Deleted | `src/main/java/com/example/busbooking/domain/model/RoleChanged.java` |  |
| Modified | [src/main/java/com/example/busbooking/exception/GlobalExceptionHandler.java](../../src/main/java/com/example/busbooking/exception/GlobalExceptionHandler.java) |  |
| Deleted | `src/main/java/com/example/busbooking/security/RoleChangeAudit.java` |  |
| Modified | [src/main/java/com/example/busbooking/security/SecurityConfig.java](../../src/main/java/com/example/busbooking/security/SecurityConfig.java) |  |
| Modified | [src/main/resources/application-test.properties](../../src/main/resources/application-test.properties) |  |
| Modified | [src/main/resources/application.properties](../../src/main/resources/application.properties) |  |
| Added | [src/main/resources/db/migration/V30__replace_super_admin_with_admin.sql](../../src/main/resources/db/migration/V30__replace_super_admin_with_admin.sql) |  |
| Modified | [src/main/resources/db/seed/R__dev_seed_data.sql](../../src/main/resources/db/seed/R__dev_seed_data.sql) |  |
| Modified | [src/main/resources/logback-spring.xml](../../src/main/resources/logback-spring.xml) |  |
| Added | [src/test/java/com/example/busbooking/api/AdminConsoleIntegrationTest.java](../../src/test/java/com/example/busbooking/api/AdminConsoleIntegrationTest.java) |  |
| Added | [src/test/java/com/example/busbooking/api/AdminLiveHttpSmokeIT.java](../../src/test/java/com/example/busbooking/api/AdminLiveHttpSmokeIT.java) |  |
| Added | [src/test/java/com/example/busbooking/api/AdminStartupIntegrationTest.java](../../src/test/java/com/example/busbooking/api/AdminStartupIntegrationTest.java) |  |
| Modified | [src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java](../../src/test/java/com/example/busbooking/api/AuthHttpIntegrationTest.java) |  |
| Added | [src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java](../../src/test/java/com/example/busbooking/api/OpenApiConsoleContractTest.java) |  |
| Modified | [src/test/java/com/example/busbooking/api/ProfileAndRolesIntegrationTest.java](../../src/test/java/com/example/busbooking/api/ProfileAndRolesIntegrationTest.java) |  |
| Deleted | `src/test/java/com/example/busbooking/api/SuperAdminLiveHttpSmokeIT.java` |  |
| Deleted | `src/test/java/com/example/busbooking/api/SuperAdminStartupIntegrationTest.java` |  |
| Modified | [src/test/java/com/example/busbooking/business/AuthServiceTest.java](../../src/test/java/com/example/busbooking/business/AuthServiceTest.java) | Pre-existing edit only; preserved byte-for-byte |
| Added | [src/test/java/com/example/busbooking/business/BootstrapAdminServiceTest.java](../../src/test/java/com/example/busbooking/business/BootstrapAdminServiceTest.java) |  |
| Deleted | `src/test/java/com/example/busbooking/business/BootstrapSuperAdminServiceTest.java` |  |
| Deleted | `src/test/java/com/example/busbooking/business/RoleManagementServiceTest.java` |  |
| Modified | [src/test/java/com/example/busbooking/business/TotpServiceTest.java](../../src/test/java/com/example/busbooking/business/TotpServiceTest.java) |  |
| Added | [src/test/java/com/example/busbooking/config/BootstrapAdminConfigTest.java](../../src/test/java/com/example/busbooking/config/BootstrapAdminConfigTest.java) |  |
| Deleted | `src/test/java/com/example/busbooking/config/BootstrapSuperAdminConfigTest.java` |  |
| Modified | [src/test/java/com/example/busbooking/data/AuthPersistenceIntegrationTest.java](../../src/test/java/com/example/busbooking/data/AuthPersistenceIntegrationTest.java) |  |
| Modified | [src/test/java/com/example/busbooking/integration/AdminManagementIntegrationTest.java](../../src/test/java/com/example/busbooking/integration/AdminManagementIntegrationTest.java) |  |
| Modified | [src/test/java/com/example/busbooking/integration/AuthServiceIntegrationTest.java](../../src/test/java/com/example/busbooking/integration/AuthServiceIntegrationTest.java) |  |
| Modified | [src/test/java/com/example/busbooking/integration/FlywayUpgradeIntegrationTest.java](../../src/test/java/com/example/busbooking/integration/FlywayUpgradeIntegrationTest.java) |  |
