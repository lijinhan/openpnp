/*
 * Copyright (C) 2022 <mark@makr.zone>
 * inspired and based on work
 * Copyright (C) 2011 Jason von Nieda <jason@vonnieda.org>
 * 
 * This file is part of OpenPnP.
 * 
 * OpenPnP is free software: you can redistribute it and/or modify it under the terms of the GNU
 * General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 * 
 * OpenPnP is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even
 * the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General
 * Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License along with OpenPnP. If not, see
 * <http://www.gnu.org/licenses/>.
 * 
 * For more information about OpenPnP visit http://openpnp.org
 */

package org.openpnp.machine.reference.solutions;

import java.awt.event.ActionEvent;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Icon;

import org.openpnp.gui.MainFrame;
import org.openpnp.gui.support.Icons;
import org.openpnp.gui.support.LengthConverter;
import org.openpnp.machine.reference.ReferenceMachine;
import org.openpnp.machine.reference.ReferenceNozzle;
import org.openpnp.machine.reference.ReferenceNozzleTip;
import org.openpnp.machine.reference.ReferenceNozzleTipCalibration.BackgroundCalibrationMethod;
import org.openpnp.machine.reference.ReferenceNozzleTipCalibration.RecalibrationTrigger;
import org.openpnp.machine.reference.camera.ReferenceCamera;
import org.openpnp.machine.reference.wizards.ReferenceNozzleTipCalibrationWizard;
import org.openpnp.model.Length;
import org.openpnp.model.LengthUnit;
import org.openpnp.model.Location;
import org.openpnp.model.IssueText;
import org.openpnp.model.Solutions;
import org.openpnp.model.Solutions.Milestone;
import org.openpnp.model.Solutions.Severity;
import org.openpnp.model.Solutions.State;
import org.openpnp.spi.Camera;
import org.openpnp.spi.Head;
import org.openpnp.spi.Nozzle;
import org.openpnp.spi.NozzleTip;
import org.openpnp.util.Collect;
import org.openpnp.util.MovableUtils;
import org.openpnp.util.UiUtils;
import org.openpnp.util.VisionUtils;
import org.openpnp.vision.pipeline.CvPipeline;
import org.pmw.tinylog.Logger;

public class NozzleTipSolutions implements Solutions.Subject  {
    private ReferenceMachine machine;

    public NozzleTipSolutions() {
        super();
    }

    public NozzleTipSolutions setMachine(ReferenceMachine machine) {
        this.machine = machine;
        return this;
    }

    @Override
    public void findIssues(Solutions solutions) {
        if (solutions.isTargeting(Milestone.Kinematics)) {
            for (Head head : machine.getHeads()) {
                for (Nozzle n : head.getNozzles()) {
                    if (n instanceof ReferenceNozzle) {
                        ReferenceNozzle nozzle = (ReferenceNozzle) n;
                        if (!nozzle.getManualNozzleTipChangeLocation().isInitialized()) {
                            solutions.add(new Solutions.Issue(
                                    nozzle, 
                                    IssueText.of("NozzleTip.ManualChange.Issue",
                                            "Set the manual nozzle tip change location for %s.",
                                            nozzle.getName()),
                                    IssueText.of("NozzleTip.ManualChange.Solution",
                                            "Jog %s to the manual nozzle tip changing location, then press Accept.",
                                            nozzle.getName()),
                                    Solutions.Severity.Suggestion,
                                    "https://github.com/openpnp/openpnp/wiki/Kinematic-Solutions#capture-safe-z") {

                                @Override 
                                public void activate() throws Exception {
                                    MainFrame.get().getMachineControls().setSelectedTool(nozzle);
                                }

                                @Override
                                public Icon getExtendedIcon() {
                                    return Icons.nozzleTipLoad;
                                }

                                @Override 
                                public String getExtendedDescription() {
                                    return IssueText.ui("NozzleTip.ManualChange.Details",
                                            "<html><p>Jog %s to a suitable location where you can manually exchange the nozzle "
                                            + "tips.</p><br/><p>Even if you (plan to) use an automatic nozzle tip changer, it is "
                                            + "useful to have this location definied, in case you want to disable automatic changing "
                                            + "temporarily.</p><br/><p>Often it is best to move Z all the way up so the tip is well "
                                            + "reachable. On some head designs the uppermost Z position is blocked by a limiter, so "
                                            + "it is the best position to apply the necessary force when inserting the nozzle "
                                            + "tip.</p><br/><p>Note for experts: the captured location will be automatically adjusted"
                                            + " if you change the nozzle head offsets later.</p><br/><p>Press <strong>Accept</strong>"
                                            + " to store the location.</p><br/></html>",
                                            nozzle.getName());
                                }

                                @Override
                                public void setState(Solutions.State state) throws Exception {
                                    nozzle.setManualNozzleTipChangeLocation(state == State.Solved ? 
                                            nozzle.getLocation() : Location.origin);
                                    super.setState(state);
                                }
                            });
                        }
                    }
                }
            }
        }
        if (solutions.isTargeting(Milestone.Calibration)) {
            for (NozzleTip nt : machine.getNozzleTips()) {
                if (nt instanceof ReferenceNozzleTip && !((ReferenceNozzleTip) nt).isUnloadedNozzleTipStandin()) {
                    ReferenceNozzleTip nozzleTip = (ReferenceNozzleTip) nt;
                    try {
                        Camera camera = VisionUtils.getBottomVisionCamera();
                        Nozzle defaultNozzle = nozzleTip.getNozzleWhereLoaded();
                        if (defaultNozzle == null) {
                            for (Head head : machine.getHeads()) {
                                for (Nozzle nozzle : head.getNozzles()) {
                                    if (nozzle.getCompatibleNozzleTips().contains(nozzleTip)) {
                                        defaultNozzle = nozzle;
                                        break;
                                    }
                                }
                            }
                        }
                        if (defaultNozzle == null) {
                            solutions.add(new Solutions.PlainIssue(
                                    nozzleTip, 
                                    IssueText.of("NozzleTip.Incompatible.Issue",
                                            "Nozzle tip %s has no compatible nozzle.",
                                            nozzleTip.getName()),
                                    IssueText.of("NozzleTip.Incompatible.Solution",
                                            "Go to the nozzle(s) and enable the Compatible switches where appropriate."),
                                    Solutions.Severity.Error,
                                    "https://github.com/openpnp/openpnp/wiki/Setup-and-Calibration_Nozzle-Setup#nozzle-to-nozzle-tip-compatibility"));
                        }
                        else {
                            perNozzleTip(solutions, nozzleTip, camera, defaultNozzle);
                        }
                    }
                    catch (Exception e) {
                        Logger.trace(e);
                    }
                }
            }

        }
    }

    protected void perNozzleTip(Solutions solutions, ReferenceNozzleTip nozzleTip, Camera camera,
            Nozzle nozzle) {
        final Length oldVisionDiameter = nozzleTip.getCalibration().getCalibrationTipDiameter();
        final RecalibrationTrigger oldRecalibrationTrigger = nozzleTip.getCalibration().getRecalibrationTrigger();
        final boolean oldFailHoming = nozzleTip.getCalibration().isFailHoming();
        final BackgroundCalibrationMethod oldBackgroundCalibrationMethod = nozzleTip.getCalibration().getBackgroundCalibrationMethod();
        final CvPipeline oldPipeline = nozzleTip.getCalibration().getPipeline(); 
        LengthConverter lengthConverter = new LengthConverter(); 

        if (!nozzleTip.getCalibration().isEnabled()) {
            solutions.add(machine.getVisionSolutions().new VisionFeatureIssue(
                    nozzleTip,
                    (ReferenceCamera) camera,
                    oldVisionDiameter,
                    IssueText.of("NozzleTip.Enable.Issue", "Enable nozzle tip %s calibration.",
                            nozzleTip.getName()),
                    IssueText.of("NozzleTip.Enable.Solution",
                            "Enable run-out, background and offset calibration for nozzle tip %s.",
                            nozzleTip.getName()),
                    Solutions.Severity.Suggestion,
                    "https://github.com/openpnp/openpnp/wiki/Nozzle-Tip-Calibration-Setup") {

                @Override 
                public void activate() throws Exception {
                    super.activate();
                    MainFrame.get().getMachineControls().setSelectedTool(nozzle);
                }

                @Override 
                public String getExtendedDescription() {
                    return IssueText.ui("NozzleTip.Enable.Details",
                            "<html><p>It is recommended to enable nozzle tip calibration for run-out and precision "
                            + "camera offsets. For more information, press the blue Info button (below) to open the "
                            + "Wiki.</p><br/>%1$s<p>Press the <strong>Center Nozzle</strong> button (below) to center"
                            + " nozzle %2$s over the camera %3$s.</p><br/><p>Adjust the <strong>Feature "
                            + "diameter</strong> up and down and see if it is detected right in the camera view. A "
                            + "green circle and cross-hairs should appear and hug the wanted contour. Zoom the camera"
                            + " using the scroll-wheel. Make sure to target a circular edge that can be detected "
                            + "consistently even when seen from the side. This means it has to be a rather "
                            + "sharp-angled edge. To eliminate nozzle and camera tilt errors, choose a contour that "
                            + "is lowest in Z on the nozzle tip. Typically, the air bore contour is "
                            + "targeted.</p><br/><p>Then press Accept to enable and perform the nozzle tip "
                            + "calibration.</p></html>",
                            (nozzleTip != nozzle.getNozzleTip()
                            ? IssueText.ui("NozzleTip.Enable.Load", "<p>Load nozzle tip %s to nozzle %s.</p><br/>",
                                    nozzleTip.getName(), nozzle.getName())
                            : IssueText.ui("NozzleTip.Enable.Loaded", "<p>Nozzle tip %s is already loaded on nozzle %s.</p><br/>",
                                    nozzleTip.getName(), nozzle.getName())), nozzle.getName(),
                            camera.getName());
                }

                @Override
                public Solutions.Issue.CustomProperty[] getProperties() {
                    Solutions.Issue.CustomProperty[] props1 = super.getProperties();
                    Solutions.Issue.CustomProperty[] props0 = new Solutions.Issue.CustomProperty[] {
                            nozzleTipLoadActionProperty(this, nozzle, nozzleTip),
                            new Solutions.Issue.ActionProperty( 
                                    "", IssueText.ui("NozzleTip.Center.ToolTip", "Center nozzle %s over camera %s",
                                            nozzle.getName(), camera.getName())) {
                                @Override
                                public Action get() {
                                    return new AbstractAction(IssueText.ui("NozzleTip.Center", "Center Nozzle"), Icons.centerTool) {
                                        @Override
                                        public void actionPerformed(ActionEvent e) {
                                            UiUtils.submitUiMachineTask(() -> {
                                                if (nozzleTip != nozzle.getNozzleTip()) {
                                                    throw new Exception(IssueText.ui("NozzleTip.NotLoaded",
                                                            "The nozzle tip %s is not loaded on nozzle %s.",
                                                            nozzleTip.getName(), nozzle.getName()));
                                                }
                                                MovableUtils.moveToLocationAtSafeZ(nozzle, camera.getLocation(nozzle));
                                                MovableUtils.fireTargetedUserAction(nozzle);
                                            });
                                        }
                                    };
                                }
                            },
                    };
                    return Collect.concat(props0, props1);
                }

                @Override
                public void setState(Solutions.State state) throws Exception {
                    if (state == State.Solved) {
                        if (nozzleTip != nozzle.getNozzleTip()) {
                            throw new Exception(IssueText.ui("NozzleTip.NotLoaded",
                                    "The nozzle tip %s is not loaded on nozzle %s.",
                                    nozzleTip.getName(), nozzle.getName()));
                        }
                        final State oldState = getState();
                        UiUtils.submitUiMachineTask(
                                () -> {
                                    // Perform preliminary camera calibration. 
                                    Length visionDiameter = camera.getUnitsPerPixel().getLengthX().multiply(featureDiameter);
                                    nozzleTip.getCalibration().setCalibrationTipDiameter(visionDiameter);
                                    Logger.info("Set nozzle tip "+nozzleTip.getName()+" vision diameter to "+visionDiameter+" (previously "+oldVisionDiameter+")");
                                    nozzleTip.getCalibration().setEnabled(true);
                                    nozzleTip.getCalibration().resetPipeline();
                                    nozzleTip.getCalibration().setRecalibrationTrigger(RecalibrationTrigger.MachineHome);
                                    nozzleTip.getCalibration().setFailHoming(false);
                                    nozzleTip.getCalibration().calibrate((ReferenceNozzle) nozzle);
                                    return true;
                                },
                                (result) -> {
                                    UiUtils.messageBoxOnException(() -> super.setState(state));
                                },
                                (t) -> {
                                    UiUtils.showError(t);
                                    // restore old state
                                    UiUtils.messageBoxOnException(() -> setState(oldState));
                                });
                    }
                    else {
                        // Restore the old vision diameter.
                        nozzleTip.getCalibration().setCalibrationTipDiameter(oldVisionDiameter);
                        nozzleTip.getCalibration().setEnabled(false);
                        nozzleTip.getCalibration().setPipeline(oldPipeline);
                        nozzleTip.getCalibration().setFailHoming(oldFailHoming);
                        nozzleTip.getCalibration().setRecalibrationTrigger(oldRecalibrationTrigger);
                        super.setState(state);
                    }
                }
            });
        }
        else { 
            if (nozzleTip.getMaxPickTolerance().compareTo(new Length(1.0, LengthUnit.Millimeters)) > 0) {
                solutions.add(new Solutions.PlainIssue(
                        nozzleTip, 
                        IssueText.of("NozzleTip.Tolerance.Issue",
                                "Nozzle tip %1$s has a large Max. Pick Tolerance of %2$s.",
                                nozzleTip.getName(), lengthConverter.convertForward(nozzleTip.getMaxPickTolerance())),
                        IssueText.of("NozzleTip.Tolerance.Solution",
                                "Set the Max. Pick Tolerance to the actual pick errors you expect. Press the blue info "
                                + "button (below) for more information."),
                        Severity.Error,
                        "https://github.com/openpnp/openpnp/wiki/Setup-and-Calibration_Nozzle-Setup#nozzle-tip-configuration"));
            }
            else if (nozzleTip.getMinPartDiameter().compareTo(nozzleTip.getMaxPickTolerance().multiply(2)) <= 0) {
                solutions.add(new Solutions.PlainIssue(
                        nozzleTip, 
                        IssueText.of("NozzleTip.MinDiameter.Issue",
                                "Nozzle tip %1$s has an invalid Min. Part Diameter of %2$s.",
                                nozzleTip.getName(), lengthConverter.convertForward(nozzleTip.getMinPartDiameter())),
                        IssueText.of("NozzleTip.MinDiameter.Solution",
                                "Make the Min. Part Diameter at least as big as the nozzle tip air bore plus two times "
                                + "the Max. Pick Tolerance of %s. Press the blue info button (below) for more "
                                + "information.",
                                lengthConverter.convertForward(nozzleTip.getMaxPickTolerance())),
                        Severity.Error,
                        "https://github.com/openpnp/openpnp/wiki/Setup-and-Calibration_Nozzle-Setup#nozzle-tip-configuration"));
            }
            else if (nozzleTip.getMinPartDiameter().compareTo(nozzleTip.getMaxPartDiameter()) >= 0) {
                solutions.add(new Solutions.PlainIssue(
                        nozzleTip, 
                        IssueText.of("NozzleTip.MaxDiameter.Issue",
                                "Nozzle tip %s has a Max. Part Diameter that is not larger than the Min. Part Diameter.",
                                nozzleTip.getName()),
                        IssueText.of("NozzleTip.MaxDiameter.Solution",
                                "Make sure the Max. Part Diameter is larger than the Min. Part Diameter. Press the blue"
                                + " info button (below) for more information."),
                        Severity.Error,
                        "https://github.com/openpnp/openpnp/wiki/Setup-and-Calibration_Nozzle-Setup#nozzle-tip-configuration"));
            }
            if (oldBackgroundCalibrationMethod == BackgroundCalibrationMethod.None) {
                solutions.add(new Solutions.Issue(
                        nozzleTip, 
                        IssueText.of("NozzleTip.Background.Issue",
                                "Set background calibration method for %s.",
                                nozzleTip.getName()),
                        IssueText.of("NozzleTip.Background.Solution",
                                "Depending on the type of nozzle tip or shade, select the proper background "
                                + "calibration."),
                        Solutions.Severity.Suggestion,
                        "https://github.com/openpnp/openpnp/wiki/Nozzle-Tip-Background-Calibration") {

                    @Override 
                    public void activate() throws Exception {
                        MainFrame.get().getMachineControls().setSelectedTool(nozzle);
                    }

                    @Override 
                    public String getExtendedDescription() {
                        return IssueText.ui("NozzleTip.Background.Details",
                                "<html><p>Select the proper background calibration.</p><br/><p><strong "
                                + "color=\"red\">CAUTION</strong>: Nozzle %1$s will move over camera %2$s and perform a new"
                                + " nozzle tip calibration calibration, including the enabled background calibration. Any"
                                + " problems will be indicated with purple highlights.</p><br/><p>When ready, press "
                                + "Accept.</p>%3$s</html>",
                                nozzle.getName(), camera.getName(),
                                (getState() == State.Solved
                                ? IssueText.ui("NozzleTip.Background.Results",
                                        "<br/><h4>Results</h4><p style=\"max-width: 40em\">%s</p><br/>"
                                                + "<p>More information on the Calibration tab of nozzle tip %s.</p>",
                                        nozzleTip.getCalibration().getBackgroundDiagnostics()
                                                .replace("<html>", "").replace("</html>", "").replace("<hr/>", "<br/>"),
                                        nozzleTip.getName())
                                : ""));
                    }

                    @Override
                    public Solutions.Issue.CustomProperty[] getProperties() {
                        return new Solutions.Issue.CustomProperty[] {
                                nozzleTipLoadActionProperty(this, nozzle, nozzleTip),
                        };
                    }

                    @Override
                    public Solutions.Issue.Choice[] getChoices() {
                        return new Solutions.Issue.Choice[] {
                                new Solutions.Issue.Choice(BackgroundCalibrationMethod.BrightnessAndKeyColor, 
                                        IssueText.ui("NozzleTip.Background.KeyColor",
                                                "<html><h3>Brighness and Key-Color</h3><p>The nozzle tip and/or background (shade) is "
                                                + "color-keyed so computer vision can robustly distinguish background pixels from "
                                                + "foreground pixels (\"green-screening\"). Use for green Juki style nozzles.</p></html>"),
                                                null),
                                new Solutions.Issue.Choice(BackgroundCalibrationMethod.Brightness, 
                                        IssueText.ui("NozzleTip.Background.Brightness",
                                                "<html><h3>Brightness</h3><p>The background is just dark, the foreground is "
                                                + "distinguished by brighness only.</p><br/></html>"),
                                                null),
                        };
                    }

                    @Override
                    public void setState(Solutions.State state) throws Exception {
                        nozzleTip.getCalibration().setBackgroundCalibrationMethod(
                                state == State.Solved ? 
                                        (BackgroundCalibrationMethod) getChoice() : oldBackgroundCalibrationMethod);
                        if (state == State.Solved) {
                            if (nozzleTip != nozzle.getNozzleTip()) {
                                throw new Exception(IssueText.ui("NozzleTip.NotLoaded",
                                        "The nozzle tip %s is not loaded on nozzle %s.",
                                        nozzleTip.getName(), nozzle.getName()));
                            }
                            UiUtils.submitUiMachineTask(() -> {
                                nozzleTip.getCalibration().calibrate((ReferenceNozzle) nozzle);
                                UiUtils.messageBoxOnExceptionLater(() -> {
                                    super.setState(state);
                                    ReferenceNozzleTipCalibrationWizard.showBackgroundProblems(nozzleTip, false);
                                });
                            });
                        }
                        else {
                            super.setState(state);
                        }
                    }
                });
            }
        }
    }

    protected Solutions.Issue.ActionProperty nozzleTipLoadActionProperty(Solutions.Issue issue, Nozzle nozzle,
            ReferenceNozzleTip nozzleTip) {
        return issue.new ActionProperty( 
                "", IssueText.ui("NozzleTip.Load.ToolTip", "Load nozzle tip %s on %s",
                        nozzleTip.getName(), nozzle.getName())) {
            @Override
            public Action get() {
                return new AbstractAction(IssueText.ui("NozzleTip.Load",
                        "Load Nozzle Tip %s", nozzleTip.getName()), Icons.nozzleTipLoad) {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        UiUtils.submitUiMachineTask(() -> {
                            if (nozzleTip == nozzle.getNozzleTip()) {
                                throw new Exception(IssueText.ui("NozzleTip.AlreadyLoaded",
                                        "The nozzle tip %s is already loaded on nozzle %s.",
                                        nozzleTip.getName(), nozzle.getName()));
                            }
                            nozzle.loadNozzleTip(nozzleTip);
                        });
                    }
                };
            }
        };
    }

}
