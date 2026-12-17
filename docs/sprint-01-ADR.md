# Team 2 architecture decisions for Sprint 1

Jon Purvis, Joe Dolan, and John William Coddington III

The assignment defined much of the architecture. During Sprint 1, the
services did not yet communicate with each other.

## Starting point

We used Joe Dolan’s Catalog project from AS05 because it ran on his laptop.
John and Jon had trouble running it locally. Joe adapted the existing
Catalog code to form the basis of the Inventory service. The team shared
the work and retained its approval process.

## CI pipeline

We split the pipeline by service and chose to run it selectively across
branches.

## Contracts and envelopes

We kept the supplied envelope format and included only the required
information in each event. We renamed `data` to `payload` to make the
field’s purpose clearer when discussing events.
