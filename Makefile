JAR := target/shed-2.0.0.jar
DEMO_ANIMATIONS := reading typing insertion deletion rewrite interrupt search navigate target checking passed failed conflict file-create file-modify file-rename file-delete terminal
DEMO_TARGETS := $(addprefix demo-,$(DEMO_ANIMATIONS))
LOOP ?= 0
ANIMATIONS ?=
ARGS ?=
SCM_BASELINE_JAR ?=
SCM_PERF_PAIRS ?= 3
SCM_PERF_IDLE ?= 0
PREFIX ?= $(HOME)/.local
BINDIR ?= $(PREFIX)/bin
LIBDIR ?= $(PREFIX)/lib/shed
LAUNCHER := scripts/shed
TOOLCHAIN := scripts/resolve-toolchain.sh
CLASS_CACHE := scripts/shed-cds.sh
SOURCES := $(shell find src/main assets -type f 2>/dev/null)
RUN_GOALS := $(if $(filter run,$(MAKECMDGOALS)),$(filter-out run,$(MAKECMDGOALS)),)
RUN_ARGS := $(strip $(ARGS) $(RUN_GOALS))

.PHONY: demo-workbench demo-find demo-ui check-scm-performance all build run demo demo-delegation demo-chat demo-completion demo-list $(DEMO_TARGETS) profile-startup test check clean install uninstall help $(RUN_GOALS)

all: build

build: $(JAR)

$(JAR): pom.xml $(SOURCES)
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 maven=$$($(TOOLCHAIN) maven) || exit $$?; \
	 JAVA_HOME="$$java_home" "$$maven" -B -q -DskipTests package

run: $(JAR)
	@$(LAUNCHER) $(RUN_ARGS)

demo $(DEMO_TARGETS): $(JAR)
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 output="$$(pwd -P)/target/agent-$@-$$(date +%Y%m%d-%H%M%S)-$$$$"; \
	 printf 'Starting the disposable live agent demo: changes, navigation, checks and conflicts. Watch the Shed window.\nResults: %s\n' "$$output"; \
	 python3 scripts/test-agent-desktop.py --jdk "$$java_home" --jar "$(abspath $(JAR))" \
	   --output "$$output" --git-fixture --visual-only --animation-demo $(if $(filter demo,$@),$(if $(ANIMATIONS),--animation $(ANIMATIONS),),--animation $(@:demo-%=%)) $(if $(filter 1,$(LOOP)),--loop,)
	$(if $(and $(filter demo,$@),$(if $(ANIMATIONS),,yes),$(if $(filter 1,$(LOOP)),,yes)),@$(MAKE) demo-workbench,@true)

demo-chat: demo-delegation

demo-ui demo-workbench: $(JAR)
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 output="$$(pwd -P)/target/agent-ui-$$(date +%Y%m%d-%H%M%S)-$$$$"; \
	 python3 scripts/test-agent-delegation.py --jdk "$$java_home" --jar "$(abspath $(JAR))" --output "$$output" --workbench --demo

demo-find: $(JAR)
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 output="$$(pwd -P)/target/agent-find-$$(date +%Y%m%d-%H%M%S)-$$$$"; \
	 python3 scripts/test-agent-delegation.py --jdk "$$java_home" --jar "$(abspath $(JAR))" --output "$$output" --ui --demo

demo-delegation demo-completion: $(JAR)
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 output="$$(pwd -P)/target/agent-delegation-$$(date +%Y%m%d-%H%M%S)-$$$$"; \
	 printf 'Running the ongoing CLI chat demo with a fixed Java test agent; no cloud model.\nResults: %s\n' "$$output"; \
	 python3 scripts/test-agent-delegation.py --jdk "$$java_home" --jar "$(abspath $(JAR))" --output "$$output" --chat $(if $(filter demo-completion,$@),--inline,) --demo

demo-list:
	@python3 scripts/test-agent-desktop.py --list-animations

check-scm-performance: $(JAR)
	@test -n "$(SCM_BASELINE_JAR)" || { printf '%s\n' 'Set SCM_BASELINE_JAR to a preserved pre-change Shed JAR.' >&2; exit 2; }
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 output="$$(pwd -P)/target/scm-performance-$$(date +%Y%m%d-%H%M%S)-$$$$"; \
	 python3 scripts/test-scm-performance.py --jdk "$$java_home" --jar "$(abspath $(JAR))" \
	   --baseline-jar "$(SCM_BASELINE_JAR)" --pairs "$(SCM_PERF_PAIRS)" $(if $(filter 1,$(SCM_PERF_IDLE)),--idle-workers,) --output "$$output"

profile-startup: $(JAR)
	@SHED_STARTUP_PROFILE=1 $(LAUNCHER) $(ARGS)

install: $(JAR) $(LAUNCHER) $(TOOLCHAIN) $(CLASS_CACHE)
	install -d "$(DESTDIR)$(BINDIR)" "$(DESTDIR)$(LIBDIR)"
	install -m 755 $(LAUNCHER) "$(DESTDIR)$(BINDIR)/shed"
	install -m 755 $(TOOLCHAIN) "$(DESTDIR)$(LIBDIR)/resolve-toolchain.sh"
	install -m 755 $(CLASS_CACHE) "$(DESTDIR)$(LIBDIR)/shed-cds.sh"
	install -m 644 $(JAR) "$(DESTDIR)$(LIBDIR)/$(notdir $(JAR))"

uninstall:
	rm -f "$(DESTDIR)$(BINDIR)/shed" "$(DESTDIR)$(LIBDIR)/resolve-toolchain.sh" "$(DESTDIR)$(LIBDIR)/shed-cds.sh" "$(DESTDIR)$(LIBDIR)/$(notdir $(JAR))"
	rmdir --ignore-fail-on-non-empty "$(DESTDIR)$(LIBDIR)" "$(DESTDIR)$(BINDIR)" 2>/dev/null || true

test:
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 maven=$$($(TOOLCHAIN) maven) || exit $$?; \
	 JAVA_HOME="$$java_home" "$$maven" -B -q -Djava.awt.headless=true test

check: test build

clean:
	@java_home=$$($(TOOLCHAIN) home) || exit $$?; \
	 maven=$$($(TOOLCHAIN) maven) || exit $$?; \
	 JAVA_HOME="$$java_home" "$$maven" -B -q clean

help:
	@printf '%s\n' 'make demo-ui            show the complete agent workbench tour (also make demo-workbench)'
	@printf '%s\n' 'make demo-find          show just the agent Find/pointer tour'
	@printf '%s\n' 'make check-scm-performance SCM_BASELINE_JAR=/path/to/before.jar  opt-in paired desktop performance check'
	@printf '%s\n' 'make build              package Shed without tests'
	@printf '%s\n' 'make run [path ...]     rebuild if needed, then launch files or folders (make run . opens this folder)'
	@printf '%s\n' 'make demo               show the complete agent animation tour'
	@printf '%s\n' 'make demo-delegation    show ongoing chat, automatic visualization and follow-up turns'
	@printf '%s\n' 'make demo-completion    interactive fixed-response completion tour; click the editor when prompted'
	@printf '%s\n' 'make demo-list          list individual animation demos'
	@printf '%s\n' 'make demo-reading LOOP=1 replay continuously in one window; close the window to stop'
	@printf '%s\n' 'make demo-<name>        run one animation (for example, make demo-deletion)'
	@printf '%s\n' 'make profile-startup    print local startup phase timings, then keep Shed open'
	@printf '%s\n' 'make install            install the shed launcher and JAR under ~/.local'
	@printf '%s\n' 'make uninstall          remove the locally installed shed launcher and JAR'
	@printf '%s\n' 'make test               run the headless test suite'
	@printf '%s\n' 'make check              test, then package'
	@printf '%s\n' 'make clean              remove Maven build output'
