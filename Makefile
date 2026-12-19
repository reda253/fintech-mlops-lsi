PYTHON ?= python
CONTEXT ?= kind-fintech
RUN ?= 1

.PHONY: experiment
experiment:
	$(PYTHON) -B load-tests/run_experiment.py --name $(NAME) --run $(RUN) --context $(CONTEXT)

# This target intentionally plans only. Destructive runs require a separately
# approved invocation with --execute and --approved-context; no implicit opt-in.
