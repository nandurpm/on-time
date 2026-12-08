# Attendance rules

These are the current source defaults. Check **Profile → Work schedule & rules** for the actual settings on your device. Older records can retain the rules saved with the day. The default work timezone is Asia/Kolkata.

| Schedule | Default hours |
| --- | --- |
| Monday–Friday | 08:15–17:00 |
| Saturday | 08:15–15:30 |
| Sunday | Non-working by default |

## Arrivals and monthly allowances

- At or before **08:15**, arrival is on time. From **08:16 through 08:20**, a late arrival can use one of three 5-minute allowances.
- A late arrival through **08:30** can use one of three 15-minute allowances. These can also cover an arrival through 08:20 if the first allowance is exhausted.
- An allowance covers arrival only. It does not cover an early departure. For a regular shift, an uncovered late arrival or early departure normally results in a half-day.
- The allowances reset by calendar month. For example, an 08:25 punch is late even when a 15-minute allowance covers it.

## Half Day and Second Shift

On scheduled workdays, the app asks you to choose **Half Day** or **Second Shift** after 08:30 and up to the configured cutoff, which cannot exceed 12:30 for this choice. Half Day is an explicit half-day choice and does not use an early-departure permission.

For newly recorded Second Shift entries in the current source:

| Arrival in the Second Shift flow | Scheduled full-day target |
| --- | --- |
| From 08:31 through 11:30 | 19:45 |
| From 11:31 through 12:30 | 20:45 |

A same-day departure before normal shift end is **Absent** for this flow. At or after normal end it is **Half Day** until the target, unless a valid permission reduces the target enough. Previously completed days can use their saved policy; do not infer a new result from the table alone.

## Early departure, overtime, and leave

- One 1-hour and one 2-hour early-departure permission are separate monthly allowances. A permission must cover the shortfall and be available; it is not a late-arrival pass.
- Regular OT starts at 17:00 on weekdays and 15:30 on Saturday by default, with a 60-minute minimum. New records credit **completed** hours only: 50 minutes = 0 credited hours; 1 hour 50 minutes = 1 credited hour.
- On a holiday or a day configured as non-working (Sunday by default), choose **OT** or **C-OFF** at Punch In. If you select OT, eligible time is measured from Punch In, with configured breaks deducted. C-OFF follows the configured conversion rules; it is not also OT.
- **CL** means casual leave, **C-OFF** means compensatory leave, and **LOP** means loss of pay. Leave recorded in the app is not approval from an employer.
- Punch corrections need a reason. The current limit is five per account per India-time calendar month; a cloud correction can still be rejected when offline edits exceed the server quota.

## Lunch reminder

After a punch-in is saved on the device, ON TIME schedules one lunch notification
for 12:55 PM in the configured work time zone. There is no notification without
a same-day punch-in by lunchtime. Monday through Saturday use six Tamil messages;
a Sunday with a recorded punch uses English, including an OT or C-OFF workday.
This does not change the schedule, attendance calculation, or break deductions.

The Lunch reminder switch and Android notification permission must be on.
Android can delay delivery if exact alarms are unavailable. To avoid stale
notifications, ON TIME stops trying once 15 minutes have passed.

## One-off holiday swaps

In **Profile → Work Calendar → Add holiday swap**, choose a working Sunday and
the normally scheduled date that becomes a company holiday. The selected
Sunday is a regular 8:15 AM–3:30 PM shift, not OT or C-OFF within those hours.
The replacement date does not deduct personal leave. The optional checkbox
extends only the preceding Saturday to 5:00 PM and moves its OT threshold to
5:00 PM. Other weekends keep the normal weekly schedule.

Save the swap before punching or recording leave on any affected date.
The app does not add, remove or recalculate past punches when you save or
remove a swap. A previously configured holiday remains in the calendar when
a swap is removed. The 12:55 PM lunch reminder stays English on a punched
Sunday and Tamil on other punched days.
