# Bolus (Revised Draft)

> Revised 2026-11-27: These are the developer's own notes, not a manufacturer document. Doses and treatment decisions are up to your doctor.

## 1. Bolus

A bolus is also called a standard bolus; once it is set, it is delivered all at once.

t:slim X2: the minimum bolus is 0.05 U. Max Bolus is a setting on the pump, default 10 U, adjustable between 1 and 25 U, and a single bolus is limited by that setting.

An extended bolus (also called a square/dual wave bolus or combo bolus) lets you deliver part of the dose immediately and the rest slowly over a set period. It has two portions: Deliver Now and Deliver Later, default 50:50. The Deliver Now portion is a standard bolus; the split can be set to 0:100, with the whole dose in the later portion.

PS: Extended bolus is already disabled for the X2 in the app.

Only one extended bolus can be running at a time, but while its later portion is running you can deliver another standard bolus.

t:slim X2: the later portion runs for up to 8 hours; with Control-IQ on, the default and maximum is 2 hours.

PS: The X2 cannot start an extended bolus from the app, but cancelling an extended bolus started on the pump does work (tested on V7.4).

PS: The later portion also has minimum and maximum rates; when you go outside them the pump changes the duration itself. The app does not pre-check this yet; the pump adjusting the duration is normal behaviour, not a fault.

## 2. Wizard

The wizard (bolus calculator; Medtronic calls it the Bolus Wizard) puts carb counting and correction dosing in one place, and each part can run on its own: carbs only gives the food part, glucose only gives the correction part.

The wizard reads the carb ratio, target BG and correction factor from the pump profile and takes sensor glucose and insulin on board from the pump messages; it mimics the pump's own calculation with one difference: the pump puts the whole calculated correction into the Deliver Now portion of an extended bolus, while this app lets you set the extended split yourself.

The dose the wizard works out can be edited by hand; that is the pump's Bolus Override.

Terms :

Reading *Think Like a Pancreas* is recommended — the most popular beginner's book on diabetes in the US and Canada, with detailed explanations.

Carb ratio (ICR): also called insulin-to-carbohydrate ratio or insulin-to-carb (I:C) ratio— the grams of carbohydrate that 1 U of insulin covers.

Blood glucose (BG): the fingerstick we are all familiar with; testing often is a good habit. If the reading differs too much from how you feel or from the CGM, wash your hands and test again the standard way.

Sensor glucose (SGV): unlike a fingerstick, the real-time glucose reported by the CGM. Accuracy and lag differ a lot between manufacturers, brands and groups of people; when in doubt, go by the fingerstick.

Target BG: the glucose value you want to reach, set in the pump profile.

Correction factor (ISF): also called insulin sensitivity factor — how much 1 U of insulin lowers glucose, in mg/dL.

Insulin on board (IOB): insulin already delivered that has not fully taken effect yet, taken from the pump messages. Insulin pharmacokinetics are complicated, vary from person to person, and are strongly affected by injection site, temperature and activity; use it as a reference, do not worship it.

Carb formula: grams of carb ÷ carb ratio = food bolus (U).

Correction formula: (current glucose − target BG) ÷ correction factor = correction bolus (U).

Total: food bolus + correction bolus − the IOB already deducted. Note that IOB is deducted only from the correction part, never from the carbs.

PS: When carbs and glucose are entered together (or the SGV is above target), the result is the sum of the two.

PS: When the current glucose is below target, the correction bolus is 0; when insulin on board is larger than the calculated correction, the correction is also 0, and the excess is not deducted from the carbs. That is how the t:slim X2 is designed, not a bug.

## 3. Timed

First, these are special delivery methods used by advanced pump users in small circles. If you do not know how to use them, or when to use them, never turn them on.

Both methods deliberately accept some hypoglycemia risk in exchange for a better-matched glucose curve; they are not zero-risk operations. The risk is controlled by reducing the dose and by following the CGM trend. Without the reduction, it is plain gambling.

The technique has two ideas: the staggered bolus and the split bolus.

Staggered bolus: deliberately giving several small boluses in quick succession before a meal, so the insulin stacks up, starts acting sooner and gives a faster, stronger action curve. Again: dangerous! Do not use it if you do not understand it.

Use it in only two situations: eating high-GI food, where a standard bolus cannot hold the rapid rise 30 minutes to an hour after the meal; and low morning insulin sensitivity, where waiting more than half an hour still does not hold the rise. Other situations do not apply.

PS: A staggered bolus only works for pump users, and it takes delivery discipline (technique). It is a purely empirical formula, offered only to advanced users who estimate doses well, know the glucose curves of most foods and wear a CGM, at their own risk.

Example: Xiao Ming takes a 3.5 U standard bolus at breakfast and waits more than half an hour, and the rapid rise still is not held. He switches to a staggered bolus: 2 U + 1 U, with a 15 + 5 interval — 2 U, wait 15 minutes, then 1 U, wait 5 minutes, then start on the high-GI food (low-GI parts do not count toward the wait). The post-meal curve is usually better this way. A first attempt has to be reduced per the cautions below; this example only shows the split.

Rule of thumb: wait ratio 3:1 to 2:1, dose ratio 3:1 to 2:1, usually rounded to 0.5 U steps. Advanced users can try their own splits, but the dose ratio should never exceed 1:1; outside these ratios you usually do not get the effect you wanted.

Cautions:

The total wait (from the first bolus to eating) should not exceed 30 minutes, or pre-meal hypoglycemia becomes very likely; start with 15 to 20 minutes.

The dose ratio should not be worse than 1:1 — the second bolus should not exceed the first — or you tend to go low before the next meal (3 to 5 hours later).

For records and for insulin calculations, a staggered bolus counts as one bolus: it is the pre-meal bolus you were going to take anyway — only the delivery is slightly rearranged.

The first attempt must be reduced: at least 0.5 to 1 U below what used to be your "correct" dose. To judge whether the old dose was right: the difference between pre-meal glucose and pre-next-meal glucose (3.5 to 5 hours later, the flat stretch) is no more than 1 to 2 mmol/L — then the dose is basically correct. With large doses (10 U and up) cut more.

PS: The manufacturer's guide asks for at least 60 minutes between boluses, with IOB checked first. A staggered bolus deliberately squeezes that interval down to minutes; that is an informed deviation, and the price is stacking risk.

PS: Control-IQ does not suit a staggered bolus. CIQ's automatic correction assumes doses are not stacked, while a staggered bolus stacks on purpose; it does not add a correction within 60 minutes of a manual bolus, but after those 60 minutes, if glucose is still high, the automatic correction stacks onto the residual IOB from the staggered bolus into a third layer you never planned. If you want a staggered bolus, turn CIQ off first; with CIQ on, do not stagger.

How it works:

Waiting too long causes hypoglycemia, and hypoglycemia is wasted insulin. When glucose is low you eat glucose tablets (fastest) or drink a sugary drink (fast) to bring it back up; that sugar does not vanish into thin air, and insulin is still needed to cover it later.

The body rescues itself from a low, mainly through glucagon and epinephrine starting hepatic glycogenolysis within minutes and releasing glucose back into the blood — that is why a mild low can be turned around. That glucose still has to be covered by insulin later.

When glucose is high, insulin works less well: glucose toxicity and insulin resistance make each unit lower less, and the longer the curve drags, the more total insulin you need.

I do not agree with the saying that a staggered bolus "acts faster, hits harder and has a markedly prolonged action". A staggered bolus cannot conjure insulin out of thin air. The truth is: the closer your mealtime CGM curve is to a normal person's curve, the less insulin is wasted, and every unit does its job at the right time — that is what explains the effect described above. A markedly prolonged action is not what a staggered bolus necessarily produces; it is what happens when the insulin dose is too large.

A first staggered attempt must be reduced. People who switch from standard boluses generally end up lower, often by 20% to 50% (informal count). Once glucose stays stable long term it can drop further.

Split bolus: also an advanced small-circle technique — splitting a bolus that would have gone in as one dose into two, given separately, to smooth glucose. Again: dangerous! Do not use it if you do not understand it.

The biggest difference from a staggered bolus is timing: a split bolus is given after the meal, while a staggered bolus has to be given before high-GI food to get the curve you want. The two can be used together without interfering.

What you see: CGM users often notice a small peak 1.5 to 2.5 hours after a meal — glucose suddenly rises, then holds high or starts to fall.

This is actually caused by the protein- and fat-rich foods in the meal; these foods follow a different glucose curve from ordinary carbs — they are digested and absorbed through the "gluconeogenesis" pathway, so the rise comes at a different time from ordinary carbs.

It is easy to observe: skip lunch entirely and watch the afternoon. If glucose swings up and down, that is your basal settings or physiological hormones — rule those out first. If you eat only plain boiled cabbage, pure carb with almost no fat or protein, you usually will not see the late rise at all.

The fix: once you know the cause it is simple. The insulin for that late rise is not added to the pre-meal bolus (that would cause post-meal lows); instead you watch the CGM and give a small bolus ahead of time. If you always rise at 2:00 pm, give a small bolus at 1:30 to 1:45, just enough to hold that peak, and the curve looks good.

Cautions:

A split bolus dose depends only on the food you eat. With the other factors that affect steady glucose (basal rate and so on) out of the picture, and with the same food: the first time, do not split — watch the CGM curve; the second time, try the split ahead of the rise; the third time, verify. An experienced user usually settles a given representative meal in three tries and only fine-tunes from then on — so keep records.

Small doses, not large; it is all estimated by experience. A little too much (0.2 to 0.5 U in an adult) causes a low before the next meal; carry sugar with you while you are experimenting.

It must be given before glucose starts to rise. Once it is already rising, that is a rescue, not a split bolus — and it will clash with CIQ; a split bolus is premeditated and planned.

Do not give a split bolus within 2 hours before the next meal, or pre-meal glucose will certainly run low; if the split sits close to the meal, glucose may also drop fast after eating. The correct approach is to fold the correction dose into the next meal's pre-meal bolus.

Q: Why not just use an extended bolus? It saves time and effort and avoids all this complexity.

A: A slow, even delivery cannot hold the fast rise from high-GI food, so glucose easily goes out of range. But an extended bolus is not useless — it is the standard approach for high-fat meals, gastroparesis and large low-GI meals. So the three are complementary: staggered for the high-GI spike, extended for the fat tail, split for the repeat rise after a meal. Every method has its setting; the more techniques you master, the better you control.

Summary: all these words come down to one line — do not use it if you do not understand it.

This trades a certain hypoglycemia risk for a flatter glucose curve. For anyone without a verified basal rate, without knowing their own hormone cycles, without the ability and readiness to handle danger, and without enough understanding of doses and food glucose curves, the risk outweighs the benefit. Conversely, if you have used a pump and CGM for years and know your own curves, the results can be surprising.