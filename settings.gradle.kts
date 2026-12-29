rootProject.name = "blocktics"

include(
    "infrastructure:infra-persistence",
    "platform:blocktics-core",
    "modules:module-auth",
    "modules:module-users",
    "modules:module-app-registry",
    "modules:module-lifecycle",
    "modules:module-permissions",
    "modules:module-objects",
    "modules:module-site-initializer",
    "modules:module-notifications",
    "modules:module-backup",
    "modules:module-monitoring",
    "apps:app-cms",
    "apps:app-workflows"
)
