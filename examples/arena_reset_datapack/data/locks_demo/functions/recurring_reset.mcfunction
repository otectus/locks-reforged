# data/locks_demo/functions/recurring_reset.mcfunction
# OPTIONAL recurring wrapper. Resets now, then schedules ITSELF again in five minutes; nothing repeats unless
# this line schedules it. Start with: /function locks_demo:recurring_reset
# Stop with:  /schedule clear locks_demo:recurring_reset
function locks_demo:reset
schedule function locks_demo:recurring_reset 300s replace
