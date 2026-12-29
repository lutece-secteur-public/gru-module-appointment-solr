/*
 * Copyright (c) 2002-2022, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.appointment.modules.solr.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import fr.paris.lutece.plugins.appointment.business.planning.WeekDefinition;
import fr.paris.lutece.plugins.appointment.business.rule.ReservationRule;
import fr.paris.lutece.plugins.appointment.service.event.WeekDefinitionEvent;

/** The form of a week definition event, with and without a reservation rule */
class WeekDefinitionEventFormTest
{
    private static WeekDefinition week( int nIdRule )
    {
        WeekDefinition week = new WeekDefinition( );
        week.setIdReservationRule( nIdRule );
        week.setDateOfApply( LocalDate.of( 2028, 6, 5 ) );
        week.setEndingDateOfApply( LocalDate.of( 2028, 6, 11 ) );
        return week;
    }

    @Test
    void theFormOfAPeriodWithoutTypicalWeekIsTheOneOfTheEvent( )
    {
        assertEquals( 7, SolrAppointmentListener.getIdForm( new WeekDefinitionEvent( 7, week( 0 ) ), nIdRule -> null ) );
    }

    @Test
    void theFormIsReadFromTheRuleWhenTheEventDoesNotCarryIt( )
    {
        ReservationRule rule = new ReservationRule( );
        rule.setIdForm( 8 );
        assertEquals( 8, SolrAppointmentListener.getIdForm( new WeekDefinitionEvent( week( 3 ) ), nIdRule -> nIdRule == 3 ? rule : null ) );
    }

    @Test
    void aMissingRuleIsNotAnException( )
    {
        assertEquals( 0, SolrAppointmentListener.getIdForm( new WeekDefinitionEvent( week( 3 ) ), nIdRule -> null ) );
    }
}
