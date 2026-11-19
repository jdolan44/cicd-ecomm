# Team 2 ADR Document
### *Authors: Jon Purvis, Joe Dolan, and John William Coddington III*
**Note** Much of these are just decisions we made in the process of completing the project, as much of the architecture
is already layed out/defined by the instructions. For Sprint 1 in particular, there were not many decisions able to be
made yet, as the services do not communicate yet.

## Starting Point
- Chose to start with Joe Dolan's Catalog project
    -   When work was designated, Joe set up the project on his laptop.
        -   Misc. errors from John and Jon's laptops regarding running the AS05, so it was the smoothest
            transition
        -   inventory service was Catalog transitioned to inventory, meaning it was mostly copy->pasting
            code from the catalog AS05, at least for the base of it, which was Joe's responsibility,
            so work was still balanced. Note that the workflow of our project still had full team approval required
            for 
    -   Made it easier to start development, as Joe was able to put his files into the scafolding of the
        project, 

## CI Pipeline
-   Obvious decomposition of pipeline for three services
-   Not forcing the pipeline to run on every branch

## Contracts and Envelopes
-   We did not make many changes beyond the supplied envelope format within the writeup, with each event carrying the minimal
    information that is required
    -   We did make the change from `data` into `payload`, as we felt the term was more descriptive, and made discussing
        the envelopes more easily understood.

## 